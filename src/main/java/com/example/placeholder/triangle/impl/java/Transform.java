package com.example.placeholder.triangle.impl.java;

import org.jetbrains.annotations.Nullable;

/** Mesh transformation routines (transform.rs of the Rust port). */
final class Transform {

    private Transform() {}

    /* The result of a vertex insertion. */
    static final int SUCCESSFULVERTEX = 0;
    static final int ENCROACHINGVERTEX = 1;
    static final int VIOLATINGVERTEX = 2;
    static final int DUPLICATEVERTEX = 3;

    static void insertsubseg(Mesh m, Behavior b, int[] tri, int subsegmark) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void flip(Mesh m, Behavior b, int[] flipedge) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void unflip(Mesh m, Behavior b, int[] flipedge) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static int insertvertex(
            Mesh m, Behavior b, int newvertex, int[] searchtri, int @Nullable [] splitseg,
            boolean segmentflaws, boolean triflaws) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void triangulatepolygon(
            Mesh m, Behavior b, int[] firstedge, int[] lastedge, int edgecount, boolean doflip, boolean triflaws) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void deletevertex(Mesh m, Behavior b, int[] deltri) {
        throw new UnsupportedOperationException("not ported yet");
    }

    static void undovertex(Mesh m, Behavior b) {
        throw new UnsupportedOperationException("not ported yet");
    }
}