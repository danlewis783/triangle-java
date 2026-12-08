package com.example.placeholder.triangle.impl.java;

/** Divide-and-conquer Delaunay triangulation (divconq.rs of the Rust port). */
final class DivConq {

    private DivConq() {}

    /** The random seed, while it is not yet known; see Mesh.deferseed. */
    interface PendingSeed {

        /** The seed the original's sort would have left. */
        long resolve(Mesh m);
    }

    /** Form a Delaunay triangulation of the input vertices; returns the number of edges on the convex hull. */
    static int delaunay(Mesh m, Behavior b, boolean needseed) {
        throw new UnsupportedOperationException("not ported yet");
    }
}