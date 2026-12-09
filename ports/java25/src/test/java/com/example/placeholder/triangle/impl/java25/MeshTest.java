package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MeshTest {

    @Test
    void poolRecyclesMostRecentlyFreedSlotFirst() {
        Mesh.IntPool pool = new Mesh.IntPool();
        int a = pool.alloc(10);
        int b = pool.alloc(11);
        int c = pool.alloc(12);
        assertThat(new int[] {a, b, c}).containsExactly(0, 1, 2);
        pool.dealloc(a);
        pool.dealloc(c);
        assertThat(pool.items).isEqualTo(1);
        assertThat(pool.maxitems()).isEqualTo(3);
        assertThat(pool.alloc(20)).isEqualTo(c);
        assertThat(pool.alloc(21)).isEqualTo(a);
        assertThat(pool.alloc(22)).isEqualTo(3);
        assertThat(pool.get(c)).isEqualTo(20);
    }

    @Test
    void traversalVisitsItemsAllocatedDuringIt() {
        Mesh.Pool pool = new Mesh.Pool(1);
        pool.allocSlot();
        pool.traversalinit();
        assertThat(pool.traverse()).isEqualTo(1);
        assertThat(pool.traverse()).isEqualTo(-1);
        pool.allocSlot();
        assertThat(pool.traverse()).isEqualTo(2);
        pool.restart();
        pool.traversalinit();
        assertThat(pool.traverse()).isEqualTo(-1);
        assertThat(pool.maxitems()).isEqualTo(0);
    }

    @Test
    void handlesRoundTripThroughEncoding() {
        int otri = Mesh.otri(123_456, 2);
        assertThat(Mesh.tri(otri)).isEqualTo(123_456);
        assertThat(Mesh.orient(otri)).isEqualTo(2);
        assertThat(Mesh.orient(Mesh.lnext(otri))).isEqualTo(0);
        assertThat(Mesh.orient(Mesh.lprev(otri))).isEqualTo(1);
        assertThat(Mesh.tri(Mesh.lnext(otri))).isEqualTo(123_456);
        int osub = Mesh.osub(77, 1);
        assertThat(Mesh.ss(osub)).isEqualTo(77);
        assertThat(Mesh.ssorient(osub)).isEqualTo(1);
        /* The infection flag is not part of the subsegment handle. */
        assertThat((osub | 2) & ~2).isEqualTo(osub);
        assertThat(Mesh.ssorient(Mesh.ssym(osub))).isEqualTo(0);
    }

    @Test
    void randomSequenceMatchesTheCGenerator() {
        Mesh m = new Mesh();
        /* seed 1 -> (1 * 1366 + 150889) % 714025 = 152255, and so on. */
        assertThat(m.randomnation(714025)).isEqualTo(152255 / 2);
        assertThat(m.seed()).isEqualTo(152255);
        m.randomnation(3);
        assertThat(m.seed()).isEqualTo((152255L * 1366 + 150889) % 714025);
    }

    @Test
    void randomChoicesFollowTheOriginalDivision() {
        for (int choices : new int[] {1, 2, 3, 7, 1024, 1025, 5000, 714025, 1_000_000}) {
            long seed = 1;
            for (int i = 0; i < 2000; i++) {
                long before = seed;
                seed = Mesh.nextseed(seed);
                assertThat(seed).isEqualTo((before * 1366 + 150889) % 714025);
                int drawn = Mesh.choice(seed, choices);
                assertThat(drawn).isEqualTo((int) (seed / (714025 / choices + 1)));
                assertThat(drawn).isLessThan(choices);
            }
        }
    }

    @Test
    void infectionFlagSharesTheFirstSubsegmentLink() {
        Behavior b = Behavior.parse("p");
        Mesh m = new Mesh();
        m.invertices = 3;
        m.initializetrisubpools(b);
        int tri = m.maketriangle();
        int sub = m.makesubseg();
        m.infect(tri);
        assertThat(m.infected(tri)).isTrue();
        assertThat(Mesh.ss(m.tspivot(tri))).isEqualTo(Mesh.DUMMYSUB);
        /* Bonding away from orientation 0 leaves the flag alone. */
        m.tsbond(Mesh.lnext(tri), sub);
        assertThat(m.infected(tri)).isTrue();
        assertThat(m.tspivot(Mesh.lnext(tri))).isEqualTo(sub);
        assertThat(m.stpivot(sub)).isEqualTo(Mesh.lnext(tri));
        /* Bonding at orientation 0 overwrites it, as in C. */
        m.tsbond(tri, sub);
        assertThat(m.infected(tri)).isFalse();
    }

    @Test
    void freshAndDeadTriangles() {
        Behavior b = Behavior.parse("pA");
        Mesh m = new Mesh();
        m.invertices = 3;
        m.initializetrisubpools(b);
        int first = m.maketriangle();
        int second = m.maketriangle();
        assertThat(Mesh.tri(first)).isEqualTo(1);
        assertThat(Mesh.tri(second)).isEqualTo(2);
        assertThat(m.sym(first)).isEqualTo(0);
        assertThat(m.org(first)).isEqualTo(Mesh.NONE);
        m.triangledealloc(Mesh.tri(first));
        assertThat(m.deadtri(Mesh.tri(first))).isTrue();
        m.triangles.traversalinit();
        assertThat(m.triangletraverse()).isEqualTo(2);
        assertThat(m.triangletraverse()).isEqualTo(-1);
        assertThat(Mesh.tri(m.maketriangle())).isEqualTo(1);
        assertThat(m.deadtri(1)).isFalse();
    }
}
