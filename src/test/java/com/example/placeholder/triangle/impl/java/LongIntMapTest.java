package com.example.placeholder.triangle.impl.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

class LongIntMapTest {

    @Test
    void absentKeysReportAbsent() {
        LongIntMap m = new LongIntMap(0);

        assertThat(m.get(42)).isEqualTo(LongIntMap.ABSENT);
        assertThat(m.containsKey(42)).isFalse();
        assertThat(m.remove(42)).isEqualTo(LongIntMap.ABSENT);
        assertThat(m.get(Long.MIN_VALUE)).isEqualTo(LongIntMap.ABSENT);
    }

    @Test
    void putReturnsThePreviousValue() {
        LongIntMap m = new LongIntMap(4);

        assertThat(m.put(7, 1)).isEqualTo(LongIntMap.ABSENT);
        assertThat(m.put(7, 2)).isEqualTo(1);
        assertThat(m.get(7)).isEqualTo(2);
        assertThat(m.size()).isEqualTo(1);
    }

    @Test
    void rejectsTheEmptyMarkerAsAKey() {
        assertThatIllegalArgumentException().isThrownBy(() -> new LongIntMap(4).put(Long.MIN_VALUE, 1));
    }

    /**
     * Random puts and removes over a small key space, so probe runs collide and removals must shift entries back across
     * them (and around the end of the table), checked against {@link HashMap} after every operation.
     */
    @Test
    void agreesWithHashMapUnderRandomPutsAndRemoves() {
        Random random = new Random(1);
        LongIntMap m = new LongIntMap(0);
        Map<Long, Integer> expected = new HashMap<>();
        for (int op = 0; op < 200_000; op++) {
            long key = randomKey(random);
            if (random.nextInt(3) == 0) {
                Integer old = expected.remove(key);
                assertThat(m.remove(key)).as("remove %d at op %d", key, op).isEqualTo(old == null ? -1 : old);
            } else {
                int value = random.nextInt(1_000_000);
                Integer old = expected.put(key, value);
                assertThat(m.put(key, value)).as("put %d at op %d", key, op).isEqualTo(old == null ? -1 : old);
            }
            assertThat(m.size()).isEqualTo(expected.size());
        }
        for (int op = 0; op < 10_000; op++) {
            long key = randomKey(random);
            Integer value = expected.get(key);
            assertThat(m.get(key)).as("get %d", key).isEqualTo(value == null ? -1 : value);
            assertThat(m.containsKey(key)).as("containsKey %d", key).isEqualTo(value != null);
        }
    }

    /** Edge keys over a few hundred vertices, plus arbitrary longs (negative ones included). */
    private static long randomKey(Random random) {
        if (random.nextInt(4) == 0) {
            long key = random.nextLong();
            return key == Long.MIN_VALUE ? 0 : key % 512;
        }
        int a = random.nextInt(300);
        int b = random.nextInt(300);
        return Topology.edgeKey(a, b);
    }
}
