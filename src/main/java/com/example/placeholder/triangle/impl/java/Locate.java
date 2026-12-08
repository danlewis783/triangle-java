package com.example.placeholder.triangle.impl.java;

/** Point location (locate.rs of the Rust port). */
final class Locate {

    private Locate() {}

    /* The result of a point location: in a triangle, on an edge, on a vertex, or outside the mesh. */
    static final int INTRIANGLE = 0;
    static final int ONEDGE = 1;
    static final int ONVERTEX = 2;
    static final int OUTSIDE = 3;

    static void makevertexmap(Mesh m, Behavior b) {
        throw new UnsupportedOperationException("not ported yet");
    }

    /** searchtri[0] is the encoded otri to start from, and on return the one found. */
    static int preciselocate(
            Mesh m, Behavior b, double searchx, double searchy, int[] searchtri, boolean stopatsubsegment) {
        throw new UnsupportedOperationException("not ported yet");
    }

    /** searchtri[0] is the encoded otri to start from, and on return the one found. */
    static int locate(Mesh m, Behavior b, double searchx, double searchy, int[] searchtri) {
        throw new UnsupportedOperationException("not ported yet");
    }
}