package com.example.placeholder.triangle.impl.java;

import org.jetbrains.annotations.Nullable;

/** In-memory transfer of the input into the mesh and of the mesh into the output arrays (io.rs of the Rust port). */
final class Io {

    private Io() {}

    /** Check the parts of the input that the given switches will read. */
    static void validate(Behavior b, Triangle.Input input) {
        if (input.points.length % 2 != 0) {
            throw TriangleException.invalidInput("the point list must hold two coordinates per point");
        }
        int numberofpoints = input.points.length / 2;
        if (numberofpoints < 3) {
            throw TriangleException.tooFewVertices();
        }
        /* Vertex numbers are ints, and the mesh links pack a slot and two orientation bits into an int. */
        if (numberofpoints > (1 << 26)) {
            throw TriangleException.invalidInput("too many points");
        }
        if (input.numPointAttributes < 0
                || input.pointAttributes.length != (long) numberofpoints * input.numPointAttributes) {
            throw TriangleException.invalidInput(
                    "the point attribute list does not match the number of points and attributes");
        }
        if (input.pointMarkers != null && input.pointMarkers.length != numberofpoints) {
            throw TriangleException.invalidInput("the point marker list must hold one marker per point");
        }
        for (double coordinate : input.points) {
            if (Double.isNaN(coordinate) || Double.isInfinite(coordinate)) {
                throw TriangleException.nonFiniteCoordinate();
            }
        }
        if (b.poly) {
            if (input.segments.length % 2 != 0) {
                throw TriangleException.invalidInput("the segment list must hold two endpoints per segment");
            }
            if (input.segmentMarkers != null && input.segmentMarkers.length != input.segments.length / 2) {
                throw TriangleException.invalidInput("the segment marker list must hold one marker per segment");
            }
            if (input.holes.length % 2 != 0) {
                throw TriangleException.invalidInput("the hole list must hold two coordinates per hole");
            }
            if (input.regions.length % 4 != 0) {
                throw TriangleException.invalidInput("the region list must hold four numbers per region");
            }
        }
    }

    /** {@code transfernodes()}: read the vertices from memory. The input must have passed {@link #validate}. */
    static void transfernodes(Mesh m, Triangle.Input input) {
        int count = input.points.length / 2;
        m.invertices = count;
        m.nextras = input.numPointAttributes;

        /* Read the vertices: their coordinates, attributes, and markers. If no markers are specified, they default
        to zero. */
        m.inputvertices(input.points, count, input.pointAttributes, input.pointMarkers);

        /* Determine the smallest and largest x and y coordinates. */
        double[] p = input.points;
        double xmin = p[0];
        double xmax = p[0];
        double ymin = p[1];
        double ymax = p[1];
        for (int i = 1; i < count; i++) {
            double x = p[2 * i];
            double y = p[2 * i + 1];
            xmin = x < xmin ? x : xmin;
            xmax = x > xmax ? x : xmax;
            ymin = y < ymin ? y : ymin;
            ymax = y > ymax ? y : ymax;
        }
        m.xmin = xmin;
        m.xmax = xmax;
        m.ymin = ymin;
        m.ymax = ymax;
    }

    /**
     * The number each vertex goes by in the output.
     * <p>
     * The original writes the numbers over the vertices' boundary markers ({@code writenodes()},
     * {@code numbernodes()}). Here they are worked out when asked for.
     */
    private static final class Numbers {

        /** The number of the first vertex. */
        final int first;

        /**
         * How many of the vertices before each one are written, and at the end how many are in all. Null if every
         * vertex is written.
         */
        final int @Nullable [] before;

        Numbers(Mesh m, Behavior b) {
            first = b.firstnumber;
            int slots = m.vertices.length;
            if (m.vertices.items != slots || (b.jettison && m.undeads > 0)) {
                /* Dead vertices are never written, and with -j neither are those that are in no triangle. */
                int[] counts = new int[slots + 1];
                int written = 0;
                for (int v = 0; v < slots; v++) {
                    byte type = m.vertextype(v);
                    boolean left = type == Mesh.DEADVERTEX || (b.jettison && type == Mesh.UNDEADVERTEX);
                    if (!left) {
                        written++;
                    }
                    counts[v + 1] = written;
                }
                before = counts;
            } else {
                before = null;
            }
        }

        int of(int vertex) {
            int[] counts = before;
            return counts == null ? first + vertex : first + counts[vertex];
        }

        /** How many of the vertices before slot {@code slot} are written. */
        int before(int slot) {
            int[] counts = before;
            return counts == null ? slot : counts[slot];
        }

        /** Is the vertex in slot {@code slot} written? */
        boolean writes(int slot) {
            int[] counts = before;
            return counts == null || counts[slot] != counts[slot + 1];
        }
    }

    /** Is this the side of an edge from which the edge is written? */
    private static boolean isedge(int triangleloop, int trisym) {
        return Mesh.tri(triangleloop) < Mesh.tri(trisym) || Mesh.tri(trisym) == Mesh.DUMMYTRI;
    }

    /** Number the vertices and write everything the switches ask for, in the order the original writes it. */
    static Triangle.Output output(Mesh m, Behavior b) {
        announce(b);
        int points = b.jettison ? m.vertices.items - m.undeads : m.vertices.items;
        int triangles = m.triangles.items;
        int segments = m.subsegs.items;
        boolean nodes = !b.nonodewritten;
        boolean elements = !b.noelewritten;
        /* The -c switch (convex switch) causes a PSLG to be written even if none was read. */
        boolean poly = (b.poly || b.convex) && !b.nopolywritten;

        Triangle.Output out = new Triangle.Output();
        out.numPoints = points;
        out.numPointAttributes = m.nextras;
        out.numTriangles = triangles;
        out.numTriangleAttributes = m.eextras;
        out.numSegments = b.usesegments ? segments : m.hullsize;
        out.numEdges = m.edges;

        Numbers numbers = new Numbers(m, b);
        if (numbers.before(m.vertices.length) != points) {
            throw new IllegalStateException("the vertex count does not match the vertices written");
        }

        if (nodes) {
            writenodes(m, b, numbers, points, out);
        }
        if (elements || b.edgesout) {
            writeelements(m, b, numbers, elements, out);
        }
        if (poly) {
            writepoly(m, b, numbers, segments, out);
        }
        if (b.neighbors) {
            writeneighbors(m, b, out);
        }
        return out;
    }

    /** {@code writenodes()}: write the vertices. */
    private static void writenodes(Mesh m, Behavior b, Numbers numbers, int points, Triangle.Output out) {
        double[] coordinates = new double[2 * points];
        double @Nullable [] attributes = m.nextras > 0 ? new double[m.nextras * points] : null;
        int @Nullable [] markers = b.nobound ? null : new int[points];
        int written = 0;
        for (int v = 0; v < m.vertices.length; v++) {
            if (!numbers.writes(v)) {
                continue;
            }
            coordinates[2 * written] = m.x(v);
            coordinates[2 * written + 1] = m.y(v);
            if (attributes != null) {
                for (int i = 0; i < m.nextras; i++) {
                    attributes[m.nextras * written + i] = m.vreal(v, 2 + i);
                }
            }
            if (markers != null) {
                markers[written] = m.vertexmark(v);
            }
            written++;
        }
        out.points = coordinates;
        out.pointAttributes = attributes;
        out.pointMarkers = markers;
    }

    /** {@code writeelements()} and {@code writeedges()}: write the triangles and edges. */
    private static void writeelements(Mesh m, Behavior b, Numbers numbers, boolean elements, Triangle.Output out) {
        int count = m.triangles.items;
        int @Nullable [] corners = elements ? new int[3 * count] : null;
        double @Nullable [] attributes = elements && m.eextras > 0 ? new double[m.eextras * count] : null;
        int @Nullable [] edges = b.edgesout ? new int[2 * m.edges] : null;
        int @Nullable [] edgeMarkers = b.edgesout && !b.nobound ? new int[m.edges] : null;
        int written = 0;
        int edgesWritten = 0;
        for (int t = m.triangles.base(); t < m.triangles.length; t++) {
            if (m.deadtri(t)) {
                continue;
            }
            int triangleloop = Mesh.otri(t, 0);
            if (corners != null) {
                corners[3 * written] = numbers.of(m.org(triangleloop));
                corners[3 * written + 1] = numbers.of(m.dest(triangleloop));
                corners[3 * written + 2] = numbers.of(m.apex(triangleloop));
            }
            if (attributes != null) {
                for (int i = 0; i < m.eextras; i++) {
                    attributes[m.eextras * written + i] = m.elemattribute(triangleloop, i);
                }
            }
            written++;
            if (edges == null) {
                continue;
            }
            /* To loop over the set of edges, loop over all triangles, and look at the three edges of each triangle.
            If there isn't another triangle adjacent to the edge, operate on the edge. If there is another adjacent
            triangle, operate on the edge only if the current triangle has a smaller index than its neighbor. This
            way, each edge is considered only once. (C compares addresses, which agree with the indices as long as the
            allocator hands out pool blocks in ascending order.) */
            for (int orient = 0; orient < 3; orient++) {
                int side = Mesh.otri(t, orient);
                int trisym = m.sym(side);
                if (!isedge(side, trisym)) {
                    continue;
                }
                if (edgesWritten == m.edges) {
                    throw new IllegalStateException("the mesh has an edge with one side");
                }
                edges[2 * edgesWritten] = numbers.of(m.org(side));
                edges[2 * edgesWritten + 1] = numbers.of(m.dest(side));
                if (edgeMarkers != null) {
                    int marker;
                    if (b.usesegments) {
                        /* If there's no subsegment, the boundary marker is zero. */
                        int checkmark = m.tspivot(side);
                        marker = Mesh.ss(checkmark) == Mesh.DUMMYSUB ? 0 : m.mark(checkmark);
                    } else {
                        marker = Mesh.tri(trisym) == Mesh.DUMMYTRI ? 1 : 0;
                    }
                    edgeMarkers[edgesWritten] = marker;
                }
                edgesWritten++;
            }
        }
        if (written != count || (edges != null && edgesWritten != m.edges)) {
            throw new IllegalStateException("the triangle or edge count does not match the mesh");
        }
        out.triangles = corners;
        out.triangleAttributes = attributes;
        out.edges = edges;
        out.edgeMarkers = edgeMarkers;
    }

    /** {@code writepoly()}: write the segments. */
    private static void writepoly(Mesh m, Behavior b, Numbers numbers, int count, Triangle.Output out) {
        int[] segments = new int[2 * count];
        int @Nullable [] markers = b.nobound ? null : new int[count];
        int written = 0;
        for (int s = m.subsegs.base(); s < m.subsegs.length; s++) {
            if (m.deadsubseg(s)) {
                continue;
            }
            int subsegloop = Mesh.osub(s, 0);
            /* Copy indices of the segment's two endpoints. */
            segments[2 * written] = numbers.of(m.sorg(subsegloop));
            segments[2 * written + 1] = numbers.of(m.sdest(subsegloop));
            /* Copy the boundary marker. */
            if (markers != null) {
                markers[written] = m.mark(subsegloop);
            }
            written++;
        }
        out.segments = segments;
        out.segmentMarkers = markers;
    }

    /** {@code writeneighbors()}: write each triangle's three neighbors. "Outer space" is number -1. */
    private static void writeneighbors(Mesh m, Behavior b, Triangle.Output out) {
        int base = m.triangles.base();
        int slots = m.triangles.length;
        /* For each slot, how many triangles come before it; null if no slot is dead. */
        int @Nullable [] ranks = null;
        if (m.triangles.items != slots - base) {
            ranks = new int[slots];
            int rank = 0;
            for (int t = base; t < slots; t++) {
                ranks[t] = rank;
                if (!m.deadtri(t)) {
                    rank++;
                }
            }
        }
        int[] neighbors = new int[3 * m.triangles.items];
        int written = 0;
        for (int t = base; t < slots; t++) {
            if (m.deadtri(t)) {
                continue;
            }
            neighbors[3 * written] = neighborNumber(m, b, ranks, Mesh.otri(t, 1));
            neighbors[3 * written + 1] = neighborNumber(m, b, ranks, Mesh.otri(t, 2));
            neighbors[3 * written + 2] = neighborNumber(m, b, ranks, Mesh.otri(t, 0));
            written++;
        }
        out.neighbors = neighbors;
    }

    private static int neighborNumber(Mesh m, Behavior b, int @Nullable [] ranks, int triangle) {
        int neighbor = Mesh.tri(m.sym(triangle));
        if (neighbor == Mesh.DUMMYTRI) {
            return -1;
        }
        return ranks == null ? b.firstnumber + neighbor - m.triangles.base() : b.firstnumber + ranks[neighbor];
    }

    /** Say what is and is not being written, as the original does on the way. */
    private static void announce(Behavior b) {
        if (b.quiet) {
            return;
        }
        System.out.println(b.nonodewritten ? "NOT writing vertices." : "Writing vertices.");
        System.out.println(b.noelewritten ? "NOT writing triangles." : "Writing triangles.");
        if (b.poly || b.convex) {
            System.out.println(b.nopolywritten ? "NOT writing segments." : "Writing segments.");
        }
        if (b.edgesout) {
            System.out.println("Writing edges.");
        }
        if (b.neighbors) {
            System.out.println("Writing neighbors.");
        }
    }
}
