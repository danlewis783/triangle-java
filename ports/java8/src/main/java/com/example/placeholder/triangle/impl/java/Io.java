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

    /** Work on piece {@code k} of a {@link Split}: the slots {@code from} to {@code to}. */
    private interface PieceWork {

        void run(int k, int from, int to);
    }

    /** Count something in the slots {@code from} to {@code to}. */
    private interface PieceCount {

        int count(int from, int to);
    }

    /**
     * A range of slots split into pieces of about the same size, at most one for each thread, and fewer when the range
     * is too small to be worth dividing among them all.
     * <p>
     * Counting what each piece holds tells where its share of an output array begins, so the pieces can be written at
     * the same time, each in its place, in the order the original writes them: the Rust port's direct parallel output.
     */
    private static final class Split {

        /** Piece {@code k} is {@code bounds[k]} to {@code bounds[k + 1]}. */
        final int[] bounds;

        Split(int from, int to, int threads) {
            /* Writing a slot takes much less than triangulating a vertex, so a piece is several grains, and a thread
            is started only for as much work as is worth one. */
            long grain = 8L * Math.max(DivConq.GRAIN.get(), 4);
            int pieces = (int) Math.max(Math.min((to - from) / grain, Math.max(threads, 1)), 1);
            bounds = new int[pieces + 1];
            for (int k = 0; k <= pieces; k++) {
                bounds[k] = from + (int) ((long) (to - from) * k / pieces);
            }
        }

        int pieces() {
            return bounds.length - 1;
        }

        void run(PieceWork work) {
            int pieces = pieces();
            if (pieces == 1) {
                work.run(0, bounds[0], bounds[1]);
                return;
            }
            Integer[] ks = new Integer[pieces];
            for (int k = 0; k < pieces; k++) {
                ks[k] = k;
            }
            DivConq.each(ks, pieces, k -> work.run(k, bounds[k], bounds[k + 1]));
        }

        /** Where each piece's share begins, by what {@code count} counts in it; the total is the last entry. */
        int[] starts(PieceCount count) {
            int[] starts = new int[pieces() + 1];
            run((k, from, to) -> starts[k + 1] = count.count(from, to));
            for (int k = 0; k < pieces(); k++) {
                starts[k + 1] += starts[k];
            }
            return starts;
        }
    }

    /** Which slots of a pool are written. */
    private interface SlotTest {

        boolean written(int slot);
    }

    /**
     * For each slot of a pool from {@code base} on, how many of the slots before it are written: the number of the
     * item in it, counting from zero.
     * <p>
     * The original writes the numbers of the vertices over their boundary markers ({@code writenodes()},
     * {@code numbernodes()}), and finds the numbers of the triangles by numbering them as it goes. Here they are
     * worked out for every slot at once.
     */
    private static final class Numbers {

        private final int base;

        /** For each slot, how many of the slots before it are written; null if every slot is. */
        private final int @Nullable [] before;

        /** {@code all} says every slot from {@code base} to the split's end is written, whatever {@code test} says. */
        Numbers(Split split, int base, boolean all, SlotTest test) {
            this.base = base;
            if (all) {
                before = null;
                return;
            }
            int[] bounds = split.bounds;
            int[] counts = new int[bounds[split.pieces()] + 1];
            /* Count within each piece, then add what the pieces before it hold. */
            int[] totals = new int[split.pieces()];
            split.run((k, from, to) -> {
                int written = 0;
                for (int slot = from; slot < to; slot++) {
                    if (test.written(slot)) {
                        written++;
                    }
                    counts[slot + 1] = written;
                }
                totals[k] = written;
            });
            int[] offsets = new int[split.pieces()];
            for (int k = 1; k < offsets.length; k++) {
                offsets[k] = offsets[k - 1] + totals[k - 1];
            }
            split.run((k, from, to) -> {
                int offset = offsets[k];
                if (offset != 0) {
                    for (int slot = from; slot < to; slot++) {
                        counts[slot + 1] += offset;
                    }
                }
            });
            before = counts;
        }

        /** How many of the slots before {@code slot} are written. */
        int before(int slot) {
            int[] counts = before;
            return counts == null ? slot - base : counts[slot];
        }

        /** Is the item in slot {@code slot} written? */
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

        int threads = DivConq.threads(b);
        /* Dead vertices are never written, and with -j neither are those that are in no triangle. */
        Split vertexSlots = new Split(0, m.vertices.length, threads);
        Numbers vertices = new Numbers(
                vertexSlots,
                0,
                m.vertices.items == m.vertices.length && !(b.jettison && m.undeads > 0),
                v -> {
                    byte type = m.vertextype(v);
                    return !(type == Mesh.DEADVERTEX || (b.jettison && type == Mesh.UNDEADVERTEX));
                });
        if (vertices.before(m.vertices.length) != points) {
            throw new IllegalStateException("the vertex count does not match the vertices written");
        }

        if (nodes) {
            writenodes(m, b, vertexSlots, vertices, points, out);
        }
        boolean neighbors = b.neighbors;
        if (elements || b.edgesout || neighbors) {
            int base = m.triangles.base();
            Split triangleSlots = new Split(base, m.triangles.length, threads);
            Numbers live = new Numbers(
                    triangleSlots, base, triangles == m.triangles.length - base, t -> !m.deadtri(t));
            if (live.before(m.triangles.length) != triangles) {
                throw new IllegalStateException("the triangle count does not match the mesh");
            }
            if (elements || b.edgesout) {
                writeelements(m, b, triangleSlots, live, vertices, elements, out);
            }
            if (poly) {
                writepoly(m, b, vertices, threads, out);
            }
            if (neighbors) {
                writeneighbors(m, b, triangleSlots, live, out);
            }
        } else if (poly) {
            writepoly(m, b, vertices, threads, out);
        }
        return out;
    }

    /** {@code writenodes()}: write the vertices. */
    private static void writenodes(
            Mesh m, Behavior b, Split slots, Numbers vertices, int points, Triangle.Output out) {
        double[] coordinates = new double[2 * points];
        int nextras = m.nextras;
        double @Nullable [] attributes = nextras > 0 ? new double[nextras * points] : null;
        int @Nullable [] markers = b.nobound ? null : new int[points];
        slots.run((k, from, to) -> {
            int written = vertices.before(from);
            for (int v = from; v < to; v++) {
                if (!vertices.writes(v)) {
                    continue;
                }
                coordinates[2 * written] = m.x(v);
                coordinates[2 * written + 1] = m.y(v);
                if (attributes != null) {
                    for (int i = 0; i < nextras; i++) {
                        attributes[nextras * written + i] = m.vreal(v, 2 + i);
                    }
                }
                if (markers != null) {
                    markers[written] = m.vertexmark(v);
                }
                written++;
            }
        });
        out.points = coordinates;
        out.pointAttributes = attributes;
        out.pointMarkers = markers;
    }

    /** {@code writeelements()} and {@code writeedges()}: write the triangles and edges. */
    private static void writeelements(
            Mesh m, Behavior b, Split slots, Numbers live, Numbers vertices, boolean elements, Triangle.Output out) {
        int count = m.triangles.items;
        int eextras = m.eextras;
        int @Nullable [] corners = elements ? new int[3 * count] : null;
        double @Nullable [] attributes = elements && eextras > 0 ? new double[eextras * count] : null;
        int @Nullable [] edges = b.edgesout ? new int[2 * m.edges] : null;
        int @Nullable [] edgeMarkers = b.edgesout && !b.nobound ? new int[m.edges] : null;
        int first = b.firstnumber;
        /* Where each piece's edges begin. */
        int[] edgeStarts = edges == null ? new int[slots.pieces() + 1] : slots.starts((from, to) -> {
            int found = 0;
            for (int t = from; t < to; t++) {
                if (m.deadtri(t)) {
                    continue;
                }
                for (int orient = 0; orient < 3; orient++) {
                    int side = Mesh.otri(t, orient);
                    if (isedge(side, m.sym(side))) {
                        found++;
                    }
                }
            }
            return found;
        });
        if (edges != null && edgeStarts[slots.pieces()] != m.edges) {
            throw new IllegalStateException("the edge count does not match the mesh");
        }
        slots.run((k, from, to) -> {
            int written = live.before(from);
            int edgesWritten = edgeStarts[k];
            for (int t = from; t < to; t++) {
                if (m.deadtri(t)) {
                    continue;
                }
                int triangleloop = Mesh.otri(t, 0);
                if (corners != null) {
                    corners[3 * written] = first + vertices.before(m.org(triangleloop));
                    corners[3 * written + 1] = first + vertices.before(m.dest(triangleloop));
                    corners[3 * written + 2] = first + vertices.before(m.apex(triangleloop));
                }
                if (attributes != null) {
                    for (int i = 0; i < eextras; i++) {
                        attributes[eextras * written + i] = m.elemattribute(triangleloop, i);
                    }
                }
                written++;
                if (edges == null) {
                    continue;
                }
                /* To loop over the set of edges, loop over all triangles, and look at the three edges of each
                triangle. If there isn't another triangle adjacent to the edge, operate on the edge. If there is
                another adjacent triangle, operate on the edge only if the current triangle has a smaller index than
                its neighbor. This way, each edge is considered only once. (C compares addresses, which agree with the
                indices as long as the allocator hands out pool blocks in ascending order.) */
                for (int orient = 0; orient < 3; orient++) {
                    int side = Mesh.otri(t, orient);
                    int trisym = m.sym(side);
                    if (!isedge(side, trisym)) {
                        continue;
                    }
                    edges[2 * edgesWritten] = first + vertices.before(m.org(side));
                    edges[2 * edgesWritten + 1] = first + vertices.before(m.dest(side));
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
        });
        out.triangles = corners;
        out.triangleAttributes = attributes;
        out.edges = edges;
        out.edgeMarkers = edgeMarkers;
    }

    /** {@code writepoly()}: write the segments. */
    private static void writepoly(Mesh m, Behavior b, Numbers vertices, int threads, Triangle.Output out) {
        int count = m.subsegs.items;
        int base = m.subsegs.base();
        Split slots = new Split(base, m.subsegs.length, threads);
        Numbers live = new Numbers(slots, base, count == m.subsegs.length - base, s -> !m.deadsubseg(s));
        int[] segments = new int[2 * count];
        int @Nullable [] markers = b.nobound ? null : new int[count];
        int first = b.firstnumber;
        slots.run((k, from, to) -> {
            int written = live.before(from);
            for (int s = from; s < to; s++) {
                if (m.deadsubseg(s)) {
                    continue;
                }
                int subsegloop = Mesh.osub(s, 0);
                /* Copy indices of the segment's two endpoints. */
                segments[2 * written] = first + vertices.before(m.sorg(subsegloop));
                segments[2 * written + 1] = first + vertices.before(m.sdest(subsegloop));
                /* Copy the boundary marker. */
                if (markers != null) {
                    markers[written] = m.mark(subsegloop);
                }
                written++;
            }
        });
        out.segments = segments;
        out.segmentMarkers = markers;
    }

    /** {@code writeneighbors()}: write each triangle's three neighbors. "Outer space" is number -1. */
    private static void writeneighbors(Mesh m, Behavior b, Split slots, Numbers live, Triangle.Output out) {
        int[] neighbors = new int[3 * m.triangles.items];
        int first = b.firstnumber;
        slots.run((k, from, to) -> {
            int written = live.before(from);
            for (int t = from; t < to; t++) {
                if (m.deadtri(t)) {
                    continue;
                }
                neighbors[3 * written] = neighborNumber(m, first, live, Mesh.otri(t, 1));
                neighbors[3 * written + 1] = neighborNumber(m, first, live, Mesh.otri(t, 2));
                neighbors[3 * written + 2] = neighborNumber(m, first, live, Mesh.otri(t, 0));
                written++;
            }
        });
        out.neighbors = neighbors;
    }

    private static int neighborNumber(Mesh m, int first, Numbers live, int triangle) {
        int neighbor = Mesh.tri(m.sym(triangle));
        return neighbor == Mesh.DUMMYTRI ? -1 : first + live.before(neighbor);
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
