package com.example.placeholder.triangle.impl.java;

import java.util.Arrays;

/**
 * A hash map from {@code long} keys to {@code int} values over two parallel arrays, so the mesher's edge-keyed lookups
 * (keys from {@link Topology#edgeKey}) neither box nor allocate per entry. The cavity gather probes one of these per
 * neighbour test, and boxed {@code java.util} maps there cost refinement up to 1.7x in JMH.
 * <p>
 * Open addressing with linear probing, Fibonacci hashing (the top bits of the key times the 64-bit golden ratio), at
 * most half full, and backward-shift deletion, so removals leave no tombstones and probe runs stay short.
 * {@link Long#MIN_VALUE} marks an empty slot and so cannot be a key; an edge key never has the sign bit set.
 */
final class LongIntMap {

    /** What {@link #get}, {@link #put}, and {@link #remove} return for a key that is not in the map. */
    static final int ABSENT = -1;

    private static final long EMPTY = Long.MIN_VALUE;
    private static final long GOLDEN = 0x9E3779B97F4A7C15L;

    private long[] keys;
    private int[] values;
    private int mask;
    private int shift; /* 64 - log2(capacity): keeps the top bits of the product */
    private int size;

    LongIntMap(int expectedSize) {
        int cap = 8;
        while (cap < 2 * expectedSize && cap < (1 << 30)) {
            cap <<= 1;
        }
        allocate(cap);
    }

    int size() {
        return size;
    }

    /** The value for {@code key}, or {@link #ABSENT}. */
    int get(long key) {
        int i = indexOf(key);
        return i < 0 ? ABSENT : values[i];
    }

    boolean containsKey(long key) {
        return indexOf(key) >= 0;
    }

    /**
     * Maps {@code key} to {@code value}.
     *
     * @return the previous value, or {@link #ABSENT}
     */
    int put(long key, int value) {
        if (key == EMPTY) {
            throw new IllegalArgumentException("Long.MIN_VALUE cannot be a key");
        }
        int i = slot(key);
        for (long c; (c = keys[i]) != EMPTY; i = (i + 1) & mask) {
            if (c == key) {
                int old = values[i];
                values[i] = value;
                return old;
            }
        }
        keys[i] = key;
        values[i] = value;
        if (2 * ++size > keys.length) {
            rehash(2 * keys.length);
        }
        return ABSENT;
    }

    /**
     * Removes {@code key}, shifting later entries of its probe run back so that no lookup passes an empty slot before
     * reaching its key.
     *
     * @return the removed value, or {@link #ABSENT}
     */
    int remove(long key) {
        int gap = indexOf(key);
        if (gap < 0) {
            return ABSENT;
        }
        int old = values[gap];
        size--;
        for (int j = (gap + 1) & mask; keys[j] != EMPTY; j = (j + 1) & mask) {
            /* The entry at j may fill the gap only if the gap lies on its probe
            path, from its home slot up to j. */
            int home = slot(keys[j]);
            if (((j - home) & mask) >= ((j - gap) & mask)) {
                keys[gap] = keys[j];
                values[gap] = values[j];
                gap = j;
            }
        }
        keys[gap] = EMPTY;
        return old;
    }

    /** The slot holding {@code key}, or -1. */
    private int indexOf(long key) {
        for (int i = slot(key); ; i = (i + 1) & mask) {
            long c = keys[i];
            if (c == EMPTY) {
                return -1;
            }
            if (c == key) {
                return i;
            }
        }
    }

    private int slot(long key) {
        return (int) ((key * GOLDEN) >>> shift);
    }

    private void allocate(int cap) {
        keys = new long[cap];
        Arrays.fill(keys, EMPTY);
        values = new int[cap];
        mask = cap - 1;
        shift = Long.numberOfLeadingZeros(cap - 1L);
    }

    private void rehash(int cap) {
        long[] oldKeys = keys;
        int[] oldValues = values;
        allocate(cap);
        for (int i = 0; i < oldKeys.length; i++) {
            long c = oldKeys[i];
            if (c != EMPTY) {
                int j = slot(c);
                while (keys[j] != EMPTY) {
                    j = (j + 1) & mask;
                }
                keys[j] = c;
                values[j] = oldValues[i];
            }
        }
    }
}
