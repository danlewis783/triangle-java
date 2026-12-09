package com.example.placeholder.triangle.impl.java;

import org.jetbrains.annotations.Nullable;

/**
 * Triangle 1.6, reduced to a library, in Java: a translation of the Rust port of it (the crate {@code triangle} at
 * commit 2493cfa), which keeps the algorithms, the order of every floating-point operation, and the order in which mesh
 * items are allocated and visited, so that for the same input and switches it produces the same mesh as the C library.
 * <p>
 * This is a modified version of Jonathan Richard Shewchuk's Triangle and is under Triangle's terms; see
 * TRIANGLE_LICENSE.txt.
 */
public final class Triangle {

    private Triangle() {}

    /**
     * Triangulates {@code input} as directed by a switch string such as {@code "pq30a0.05zQ"}.
     * <p>
     * The switches are those of the reduced Triangle: {@code p q a A c j z e n B P N E O X Y S l Q}, and {@code T},
     * which limits the number of threads without changing the result. Other characters are ignored.
     * <p>
     * The sequence is roughly as follows. Many of these steps can be skipped, depending on the switches.
     * <ul>
     *   <li>Transfer and triangulate the input vertices.
     *   <li>Insert the PSLG segments ({@code p}), and possibly segments on the convex hull ({@code c}).
     *   <li>Read the holes ({@code p}), regional attributes ({@code pA}), and regional area constraints
     *       ({@code pa}). Carve the holes and concavities, and spread the regional attributes and area constraints.
     *   <li>Enforce the constraints on minimum angle ({@code q}) and maximum area ({@code a}).
     *   <li>Compute the number of edges in the resulting mesh.
     *   <li>Write the requested output arrays.
     * </ul>
     *
     * @param switches the switches
     * @param input the input; it is not modified
     * @return the mesh
     * @throws TriangleException where native Triangle returns a nonzero status
     */
    public static Output triangulate(String switches, Input input) {
        Behavior b = Behavior.parse(switches);
        Mesh m = build(b, input);
        return Io.output(m, b);
    }

    /** Everything up to the output: triangulate, insert segments, carve holes, and refine, as the switches direct. */
    static Mesh build(Behavior b, Input input) {
        Io.validate(b, input);

        Mesh m = new Mesh();
        try {
            mesh(m, b, input);
        } finally {
            /* No random numbers are drawn after this, so a seed still being worked out on another thread is not
            going to be wanted. */
            m.discardseed();
        }
        return m;
    }

    private static void mesh(Mesh m, Behavior b, Input input) {
        m.steinerleft = b.steiner;
        Io.transfernodes(m, input);

        /* Triangulate the vertices. Random numbers are drawn afterwards only to locate the endpoints of segments and
        the hole and region points. */
        boolean needseed =
                b.poly
                        && !(input.segments.length == 0
                                && (b.noholes || input.holes.length == 0)
                                && input.regions.length == 0);
        m.hullsize = DivConq.delaunay(m, b, needseed);

        if (b.usesegments) {
            /* Segments will be introduced next. */
            m.checksegments = true;
            /* Insert PSLG segments and/or convex hull segments. */
            if (b.poly) {
                Segments.formskeleton(m, b, input.segments, input.segmentMarkers);
            } else {
                Segments.formskeleton(m, b, new int[0], null);
            }
        }

        if (b.poly && m.triangles.items > 0) {
            m.holes = input.holes.length / 2;
            m.regions = input.regions.length / 4;
            /* Carve out holes and concavities. */
            Carve.carveholes(m, b, input.holes, input.regions);
        } else {
            /* Without a PSLG, there can be no holes or regional attributes or area constraints. */
            m.holes = 0;
            m.regions = 0;
        }

        if (b.quality && m.triangles.items > 0) {
            /* Enforce angle and area constraints. */
            Refine.enforcequality(m, b);
        }

        /* Calculate the number of edges. */
        m.edges = (3 * m.triangles.items + m.hullsize) / 2;

        if (!b.quiet) {
            System.out.println();
        }
    }

    /**
     * The input to a triangulation. Everything except {@link #points} may be left empty. Segments, holes, and regions
     * are read only with the {@code p} switch. Every array holds exactly its items.
     */
    public static final class Input {

        /** Two coordinates per point. */
        public double[] points = new double[0];

        /** {@link #numPointAttributes} values per point. */
        public double[] pointAttributes = new double[0];

        public int numPointAttributes;

        /** One marker per point, or null for all zero. */
        public int @Nullable [] pointMarkers;

        /** Two endpoint numbers per segment. Points are numbered from 1, or from 0 with the {@code z} switch. */
        public int[] segments = new int[0];

        /** One marker per segment, or null for all zero. */
        public int @Nullable [] segmentMarkers;

        /** Two coordinates per hole. */
        public double[] holes = new double[0];

        /**
         * Four numbers per region: x, y, regional attribute (used with {@code A}), maximum area (used with {@code a}
         * without a number).
         */
        public double[] regions = new double[0];
    }

    /**
     * The result of a triangulation. The counts are always set. An array is null when the switches say not to produce
     * it, as native Triangle leaves it NULL.
     */
    public static final class Output {

        public int numPoints;
        public int numPointAttributes;
        public int numTriangles;
        public int numTriangleAttributes;

        /** Number of subsegments, or of convex hull edges if segments are not in use. */
        public int numSegments;

        public int numEdges;

        /** Two coordinates per point. Null with {@code N}. */
        public double @Nullable [] points;

        /** Null with {@code N} or when there are no point attributes. */
        public double @Nullable [] pointAttributes;

        /** Null with {@code N} or {@code B}. */
        public int @Nullable [] pointMarkers;

        /** Three corners per triangle, counterclockwise. Null with {@code E}. */
        public int @Nullable [] triangles;

        /** Null with {@code E} or when there are no triangle attributes. */
        public double @Nullable [] triangleAttributes;

        /** Three neighbors per triangle, -1 for none. Set with {@code n}. */
        public int @Nullable [] neighbors;

        /** Two endpoints per segment. Set with {@code p} or {@code c}, unless {@code P}. */
        public int @Nullable [] segments;

        /** Null when {@link #segments} is, or with {@code B}. */
        public int @Nullable [] segmentMarkers;

        /** Two endpoints per edge. Set with {@code e}. */
        public int @Nullable [] edges;

        /** Null when {@link #edges} is, or with {@code B}. */
        public int @Nullable [] edgeMarkers;
    }
}
