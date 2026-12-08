package com.example.placeholder.triangle.impl.java;

import java.util.Arrays;

/**
 * A growable {@code int[]} used as a list or a LIFO stack - the int counterpart of {@link FlatPointList}, so the
 * mesher's index lists, flood stacks, and free-slot stack hold primitives rather than boxed {@code Integer}s.
 * <p>
 * Reads are not checked against {@link #size}: an index past it but inside the backing array returns a stale value
 * rather than throwing, so callers stay within {@code [0, size())}.
 */
final class IntList {

    private int[] a;
    private int size;

    IntList() {
        this(16);
    }

    IntList(int expectedSize) {
        a = new int[Math.max(4, expectedSize)];
    }

    int size() {
        return size;
    }

    boolean isEmpty() {
        return size == 0;
    }

    int get(int i) {
        return a[i];
    }

    void set(int i, int v) {
        a[i] = v;
    }

    /** Append {@code v} (also the stack push). */
    void add(int v) {
        if (size == a.length) {
            a = Arrays.copyOf(a, 2 * a.length);
        }
        a[size++] = v;
    }

    /** Remove and return the last element (the stack pop). */
    int pop() {
        return a[--size];
    }

    void clear() {
        size = 0;
    }

    /** The elements as a tight array (a fresh copy). */
    int[] toArray() {
        return Arrays.copyOf(a, size);
    }
}
