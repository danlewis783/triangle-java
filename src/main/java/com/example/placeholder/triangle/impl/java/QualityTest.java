package com.example.placeholder.triangle.impl.java;

/** The bad triangle queues and the quality tests (qualitytest.rs of the Rust port). */
final class QualityTest {

    private QualityTest() {}

    static void initbadtriqueues(Mesh m) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void enqueuebadtriang(Mesh m, Behavior b, int badtri) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void enqueuebadtri(
            Mesh m, Behavior b, int enqtri, double minedge, int enqapex, int enqorg, int enqdest) {
        throw new UnsupportedOperationException("not ported yet");
    }

    /** The slot of the next bad triangle, or -1. */
    static int dequeuebadtriang(Mesh m) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static int checkseg4encroach(Mesh m, Behavior b, int testsubseg) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void testtriangle(Mesh m, Behavior b, int testtri) {
        throw new UnsupportedOperationException("not ported yet");
    }
}