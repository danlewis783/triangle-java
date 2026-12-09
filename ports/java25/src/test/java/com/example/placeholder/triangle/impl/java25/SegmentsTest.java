package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/*
 * segments.rs has no tests. Segment insertion needs point location, vertex insertion, and flips from other classes;
 * these cover the paths of formskeleton that don't.
 */
class SegmentsTest {

    private static Mesh collinearMesh(Behavior b) {
        Mesh m = new Mesh();
        m.invertices = 3;
        m.inputvertices(new double[] {0.0, 0.0, 1.0, 0.0, 2.0, 0.0}, 3, null, null);
        m.initializetrisubpools(b);
        return m;
    }

    @Test
    void collinearInputCountsSegmentsButInsertsNone() {
        Behavior b = Behavior.parse("pQ");
        Mesh m = collinearMesh(b);

        Segments.formskeleton(m, b, new int[] {1, 2, 2, 3}, new int[] {5, 6});

        assertThat(m.insegments).isEqualTo(2);
        assertThat(m.subsegs.items).isZero();
    }

    @Test
    void collinearInputHasNoHullToEnclose() {
        Behavior b = Behavior.parse("cQ");
        Mesh m = collinearMesh(b);

        Segments.formskeleton(m, b, new int[] {1, 2}, null);

        assertThat(m.insegments).as("segments are ignored without p").isZero();
        assertThat(m.subsegs.items).isZero();
    }
}
