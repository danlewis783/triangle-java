package com.example.placeholder.triangle.impl.java25;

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
        var b = Behavior.parse(switches);
        var m = build(b, input);
        return Io.output(m, b);
    }

    /** Everything up to the output: triangulate, insert segments, carve holes, and refine, as the switches direct. */
    static Mesh build(Behavior b, Input input) {
        Io.validate(b, input);

        var m = new Mesh();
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
        m.steinerleft = b.steiner();
        Io.transfernodes(m, input);

        /* Triangulate the vertices. Random numbers are drawn afterwards only to locate the endpoints of segments and
        the hole and region points. */
        boolean needseed =
                b.poly()
                        && !(input.segments().length == 0
                                && (b.noholes() || input.holes().length == 0)
                                && input.regions().length == 0);
        m.hullsize = DivConq.delaunay(m, b, needseed);

        if (b.usesegments()) {
            /* Segments will be introduced next. */
            m.checksegments = true;
            /* Insert PSLG segments and/or convex hull segments. */
            if (b.poly()) {
                Segments.formskeleton(m, b, input.segments(), input.segmentMarkers());
            } else {
                Segments.formskeleton(m, b, new int[0], null);
            }
        }

        if (b.poly() && m.triangles.items > 0) {
            m.holes = input.holes().length / 2;
            m.regions = input.regions().length / 4;
            /* Carve out holes and concavities. */
            Carve.carveholes(m, b, input.holes(), input.regions());
        } else {
            /* Without a PSLG, there can be no holes or regional attributes or area constraints. */
            m.holes = 0;
            m.regions = 0;
        }

        if (b.quality() && m.triangles.items > 0) {
            /* Enforce angle and area constraints. */
            Refine.enforcequality(m, b);
        }

        /* Calculate the number of edges. */
        m.edges = (3 * m.triangles.items + m.hullsize) / 2;

        if (!b.quiet()) {
            System.out.println();
        }
    }

    /**
     * The input to a triangulation. Everything except {@link #points} may be empty. Segments, holes, and regions are
     * read only with the {@code p} switch. Every array holds exactly its items; the arrays are not copied.
     * <p>
     * Start from {@link #of} and add the rest with the {@code with} methods:
     * <pre>{@code
     * var input = Triangle.Input.of(points).withSegments(segments, markers).withHoles(holes);
     * }</pre>
     *
     * @param points two coordinates per point
     * @param pointAttributes {@code numPointAttributes} values per point
     * @param numPointAttributes the number of attributes per point
     * @param pointMarkers one marker per point, or null for all zero
     * @param segments two endpoint numbers per segment; points are numbered from 1, or from 0 with the {@code z} switch
     * @param segmentMarkers one marker per segment, or null for all zero
     * @param holes two coordinates per hole
     * @param regions four numbers per region: x, y, regional attribute (used with {@code A}), maximum area (used with
     *     {@code a} without a number)
     */
    public record Input(
            double[] points,
            double[] pointAttributes,
            int numPointAttributes,
            int @Nullable [] pointMarkers,
            int[] segments,
            int @Nullable [] segmentMarkers,
            double[] holes,
            double[] regions) {

        private static final double[] NO_DOUBLES = {};
        private static final int[] NO_INTS = {};

        /**
         * Points alone, with no attributes, markers, segments, holes, or regions.
         *
         * @param points two coordinates per point
         * @return the input
         */
        public static Input of(double... points) {
            return new Input(points, NO_DOUBLES, 0, null, NO_INTS, null, NO_DOUBLES, NO_DOUBLES);
        }

        /**
         * This input with these point attributes.
         *
         * @param numPointAttributes the number of attributes per point
         * @param pointAttributes {@code numPointAttributes} values per point
         * @return the new input
         */
        public Input withPointAttributes(int numPointAttributes, double[] pointAttributes) {
            return new Input(
                    points, pointAttributes, numPointAttributes, pointMarkers, segments, segmentMarkers, holes,
                    regions);
        }

        /**
         * This input with these point markers.
         *
         * @param pointMarkers one marker per point, or null for all zero
         * @return the new input
         */
        public Input withPointMarkers(int @Nullable [] pointMarkers) {
            return new Input(
                    points, pointAttributes, numPointAttributes, pointMarkers, segments, segmentMarkers, holes,
                    regions);
        }

        /**
         * This input with these segments.
         *
         * @param segments two endpoint numbers per segment
         * @param segmentMarkers one marker per segment, or null for all zero
         * @return the new input
         */
        public Input withSegments(int[] segments, int @Nullable [] segmentMarkers) {
            return new Input(
                    points, pointAttributes, numPointAttributes, pointMarkers, segments, segmentMarkers, holes,
                    regions);
        }

        /**
         * This input with these holes.
         *
         * @param holes two coordinates per hole
         * @return the new input
         */
        public Input withHoles(double[] holes) {
            return new Input(
                    points, pointAttributes, numPointAttributes, pointMarkers, segments, segmentMarkers, holes,
                    regions);
        }

        /**
         * This input with these regions.
         *
         * @param regions four numbers per region
         * @return the new input
         */
        public Input withRegions(double[] regions) {
            return new Input(
                    points, pointAttributes, numPointAttributes, pointMarkers, segments, segmentMarkers, holes,
                    regions);
        }
    }

    /**
     * The result of a triangulation. The counts are always set. An array is null when the switches say not to produce
     * it, as native Triangle leaves it NULL.
     *
     * @param numPoints the number of points
     * @param numPointAttributes the number of attributes per point
     * @param numTriangles the number of triangles
     * @param numTriangleAttributes the number of attributes per triangle
     * @param numSegments the number of subsegments, or of convex hull edges if segments are not in use
     * @param numEdges the number of edges
     * @param points two coordinates per point; null with {@code N}
     * @param pointAttributes null with {@code N} or when there are no point attributes
     * @param pointMarkers null with {@code N} or {@code B}
     * @param triangles three corners per triangle, counterclockwise; null with {@code E}
     * @param triangleAttributes null with {@code E} or when there are no triangle attributes
     * @param neighbors three neighbors per triangle, -1 for none; set with {@code n}
     * @param segments two endpoints per segment; set with {@code p} or {@code c}, unless {@code P}
     * @param segmentMarkers null when {@code segments} is, or with {@code B}
     * @param edges two endpoints per edge; set with {@code e}
     * @param edgeMarkers null when {@code edges} is, or with {@code B}
     */
    public record Output(
            int numPoints,
            int numPointAttributes,
            int numTriangles,
            int numTriangleAttributes,
            int numSegments,
            int numEdges,
            double @Nullable [] points,
            double @Nullable [] pointAttributes,
            int @Nullable [] pointMarkers,
            int @Nullable [] triangles,
            double @Nullable [] triangleAttributes,
            int @Nullable [] neighbors,
            int @Nullable [] segments,
            int @Nullable [] segmentMarkers,
            int @Nullable [] edges,
            int @Nullable [] edgeMarkers) {}
}
