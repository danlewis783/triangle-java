package com.example.placeholder.triangle.impl.java25;

import org.jetbrains.annotations.Nullable;

import java.util.stream.IntStream;

/** In-memory transfer of the input into the mesh and of the mesh into the output arrays (io.rs of the Rust port). */
final class Io {

    private Io() {}

    /** Check the parts of the input that the given switches will read. */
    static void validate(Behavior b, Triangle.Input input) {
        if (input.points().length % 2 != 0) {
            throw TriangleException.invalidInput("the point list must hold two coordinates per point");
        }
        var numberofpoints = input.points().length / 2;
        if (numberofpoints < 3) {
            throw TriangleException.tooFewVertices();
        }
        /* Vertex numbers are ints, and the mesh links pack a slot and two orientation bits into an int. */
        if (numberofpoints > (1 << 26)) {
            throw TriangleException.invalidInput("too many points");
        }
        if (input.numPointAttributes() < 0
                || input.pointAttributes().length != (long) numberofpoints * input.numPointAttributes()) {
            throw TriangleException.invalidInput(
                    "the point attribute list does not match the number of points and attributes");
        }
        if (input.pointMarkers() != null && input.pointMarkers().length != numberofpoints) {
            throw TriangleException.invalidInput("the point marker list must hold one marker per point");
        }
        for (var coordinate : input.points()) {
            if (!Double.isFinite(coordinate)) {
                throw TriangleException.nonFiniteCoordinate();
            }
        }
        if (b.poly()) {
            if (input.segments().length % 2 != 0) {
                throw TriangleException.invalidInput("the segment list must hold two endpoints per segment");
            }
            if (input.segmentMarkers() != null && input.segmentMarkers().length != input.segments().length / 2) {
                throw TriangleException.invalidInput("the segment marker list must hold one marker per segment");
            }
            if (input.holes().length % 2 != 0) {
                throw TriangleException.invalidInput("the hole list must hold two coordinates per hole");
            }
            if (input.regions().length % 4 != 0) {
                throw TriangleException.invalidInput("the region list must hold four numbers per region");
            }
        }
    }

    /** {@code transfernodes()}: read the vertices from memory. The input must have passed {@link #validate}. */
    static void transfernodes(Mesh m, Triangle.Input input) {
        var count = input.points().length / 2;
        m.invertices = count;
        m.nextras = input.numPointAttributes();

        /* Read the vertices: their coordinates, attributes, and markers. If no markers are specified, they default
        to zero. */
        m.inputvertices(input.points(), count, input.pointAttributes(), input.pointMarkers());

        /* Determine the smallest and largest x and y coordinates. */
        double[] p = input.points();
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
     *
     * @param bounds piece {@code k} is {@code bounds[k]} to {@code bounds[k + 1]}
     */
    private record Split(int[] bounds) {

        static Split of(int from, int to, int threads) {
            /* Writing a slot takes much less than triangulating a vertex, so a piece is several grains, and a thread
            is started only for as much work as is worth one. */
            var grain = 8L * Math.max(DivConq.GRAIN.get(), 4);
            var pieces = Math.clamp((to - from) / grain, 1, Math.max(threads, 1));
            var bounds = new int[pieces + 1];
            for (var k = 0; k <= pieces; k++) {
                bounds[k] = from + (int) ((long) (to - from) * k / pieces);
            }
            return new Split(bounds);
        }

        int pieces() {
            return bounds.length - 1;
        }

        void run(PieceWork work) {
            var pieces = pieces();
            if (pieces == 1) {
                work.run(0, bounds[0], bounds[1]);
                return;
            }
            var ks = IntStream.range(0, pieces).boxed().toArray(Integer[]::new);
            DivConq.each(ks, pieces, k -> work.run(k, bounds[k], bounds[k + 1]));
        }

        /** Where each piece's share begins, by what {@code count} counts in it; the total is the last entry. */
        int[] starts(PieceCount count) {
            var starts = new int[pieces() + 1];
            run((k, from, to) -> starts[k + 1] = count.count(from, to));
            for (var k = 0; k < pieces(); k++) {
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
     *
     * @param base the first slot
     * @param counts for each slot, how many of the slots before it are written; null if every slot is
     */
    private record Numbers(int base, int @Nullable [] counts) {

        /** {@code all} says every slot from {@code base} to the split's end is written, whatever {@code test} says. */
        static Numbers of(Split split, int base, boolean all, SlotTest test) {
            if (all) {
                return new Numbers(base, null);
            }
            var bounds = split.bounds();
            var counts = new int[bounds[split.pieces()] + 1];
            /* Count within each piece, then add what the pieces before it hold. */
            var totals = new int[split.pieces()];
            split.run((k, from, to) -> {
                var written = 0;
                for (var slot = from; slot < to; slot++) {
                    if (test.written(slot)) {
                        written++;
                    }
                    counts[slot + 1] = written;
                }
                totals[k] = written;
            });
            var offsets = new int[split.pieces()];
            for (var k = 1; k < offsets.length; k++) {
                offsets[k] = offsets[k - 1] + totals[k - 1];
            }
            split.run((k, from, to) -> {
                var offset = offsets[k];
                if (offset != 0) {
                    for (var slot = from; slot < to; slot++) {
                        counts[slot + 1] += offset;
                    }
                }
            });
            return new Numbers(base, counts);
        }

        /** How many of the slots before {@code slot} are written. */
        int before(int slot) {
            return counts == null ? slot - base : counts[slot];
        }

        /** Is the item in slot {@code slot} written? */
        boolean writes(int slot) {
            return counts == null || counts[slot] != counts[slot + 1];
        }
    }

    /** Is this the side of an edge from which the edge is written? */
    private static boolean isedge(int triangleloop, int trisym) {
        return Mesh.tri(triangleloop) < Mesh.tri(trisym) || Mesh.tri(trisym) == Mesh.DUMMYTRI;
    }

    /** {@code writenodes()}'s arrays. */
    private record Nodes(double @Nullable [] points, double @Nullable [] attributes, int @Nullable [] markers) {}

    /** {@code writeelements()}'s and {@code writeedges()}'s arrays. */
    private record Elements(
            int @Nullable [] corners,
            double @Nullable [] attributes,
            int @Nullable [] edges,
            int @Nullable [] edgeMarkers) {}

    /** {@code writepoly()}'s arrays. */
    private record Poly(int @Nullable [] segments, int @Nullable [] markers) {}

    private static final Nodes NO_NODES = new Nodes(null, null, null);
    private static final Elements NO_ELEMENTS = new Elements(null, null, null, null);
    private static final Poly NO_POLY = new Poly(null, null);

    /** Number the vertices and write everything the switches ask for, in the order the original writes it. */
    static Triangle.Output output(Mesh m, Behavior b) {
        announce(b);
        var points = b.jettison() ? m.vertices.items - m.undeads : m.vertices.items;
        var triangles = m.triangles.items;
        var segments = m.subsegs.items;
        var nodes = !b.nonodewritten();
        var elements = !b.noelewritten();
        /* The -c switch (convex switch) causes a PSLG to be written even if none was read. */
        var poly = (b.poly() || b.convex()) && !b.nopolywritten();

        var threads = DivConq.threads(b);
        /* Dead vertices are never written, and with -j neither are those that are in no triangle. */
        var vertexSlots = Split.of(0, m.vertices.length, threads);
        var vertices = Numbers.of(
                vertexSlots,
                0,
                m.vertices.items == m.vertices.length && !(b.jettison() && m.undeads > 0),
                v -> switch (m.vertextype(v)) {
                    case Mesh.DEADVERTEX -> false;
                    case Mesh.UNDEADVERTEX -> !b.jettison();
                    default -> true;
                });
        if (vertices.before(m.vertices.length) != points) {
            throw new IllegalStateException("the vertex count does not match the vertices written");
        }

        var nodeArrays = nodes ? writenodes(m, b, vertexSlots, vertices, points) : NO_NODES;
        var elementArrays = NO_ELEMENTS;
        var polyArrays = NO_POLY;
        int @Nullable [] neighborArray = null;
        var neighbors = b.neighbors();
        if (elements || b.edgesout() || neighbors) {
            var base = m.triangles.base();
            var triangleSlots = Split.of(base, m.triangles.length, threads);
            var live = Numbers.of(triangleSlots, base, triangles == m.triangles.length - base, t -> !m.deadtri(t));
            if (live.before(m.triangles.length) != triangles) {
                throw new IllegalStateException("the triangle count does not match the mesh");
            }
            if (elements || b.edgesout()) {
                elementArrays = writeelements(m, b, triangleSlots, live, vertices, elements);
            }
            if (poly) {
                polyArrays = writepoly(m, b, vertices, threads);
            }
            if (neighbors) {
                neighborArray = writeneighbors(m, b, triangleSlots, live);
            }
        } else if (poly) {
            polyArrays = writepoly(m, b, vertices, threads);
        }
        return new Triangle.Output(
                points,
                m.nextras,
                triangles,
                m.eextras,
                b.usesegments() ? segments : m.hullsize,
                m.edges,
                nodeArrays.points(),
                nodeArrays.attributes(),
                nodeArrays.markers(),
                elementArrays.corners(),
                elementArrays.attributes(),
                neighborArray,
                polyArrays.segments(),
                polyArrays.markers(),
                elementArrays.edges(),
                elementArrays.edgeMarkers());
    }

    /** {@code writenodes()}: write the vertices. */
    private static Nodes writenodes(Mesh m, Behavior b, Split slots, Numbers vertices, int points) {
        var coordinates = new double[2 * points];
        var nextras = m.nextras;
        var attributes = nextras > 0 ? new double[nextras * points] : null;
        var markers = b.nobound() ? null : new int[points];
        slots.run((k, from, to) -> {
            var written = vertices.before(from);
            for (var v = from; v < to; v++) {
                if (!vertices.writes(v)) {
                    continue;
                }
                coordinates[2 * written] = m.x(v);
                coordinates[2 * written + 1] = m.y(v);
                if (attributes != null) {
                    for (var i = 0; i < nextras; i++) {
                        attributes[nextras * written + i] = m.vreal(v, 2 + i);
                    }
                }
                if (markers != null) {
                    markers[written] = m.vertexmark(v);
                }
                written++;
            }
        });
        return new Nodes(coordinates, attributes, markers);
    }

    /** {@code writeelements()} and {@code writeedges()}: write the triangles and edges. */
    private static Elements writeelements(
            Mesh m, Behavior b, Split slots, Numbers live, Numbers vertices, boolean elements) {
        var count = m.triangles.items;
        var eextras = m.eextras;
        var corners = elements ? new int[3 * count] : null;
        var attributes = elements && eextras > 0 ? new double[eextras * count] : null;
        var edges = b.edgesout() ? new int[2 * m.edges] : null;
        var edgeMarkers = b.edgesout() && !b.nobound() ? new int[m.edges] : null;
        var first = b.firstnumber();
        /* Where each piece's edges begin. */
        var edgeStarts = edges == null ? new int[slots.pieces() + 1] : slots.starts((from, to) -> {
            var found = 0;
            for (var t = from; t < to; t++) {
                if (m.deadtri(t)) {
                    continue;
                }
                for (var orient = 0; orient < 3; orient++) {
                    var side = Mesh.otri(t, orient);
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
            var written = live.before(from);
            var edgesWritten = edgeStarts[k];
            for (var t = from; t < to; t++) {
                if (m.deadtri(t)) {
                    continue;
                }
                var triangleloop = Mesh.otri(t, 0);
                if (corners != null) {
                    corners[3 * written] = first + vertices.before(m.org(triangleloop));
                    corners[3 * written + 1] = first + vertices.before(m.dest(triangleloop));
                    corners[3 * written + 2] = first + vertices.before(m.apex(triangleloop));
                }
                if (attributes != null) {
                    for (var i = 0; i < eextras; i++) {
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
                for (var orient = 0; orient < 3; orient++) {
                    var side = Mesh.otri(t, orient);
                    var trisym = m.sym(side);
                    if (!isedge(side, trisym)) {
                        continue;
                    }
                    edges[2 * edgesWritten] = first + vertices.before(m.org(side));
                    edges[2 * edgesWritten + 1] = first + vertices.before(m.dest(side));
                    if (edgeMarkers != null) {
                        edgeMarkers[edgesWritten] = edgemarker(m, b, side, trisym);
                    }
                    edgesWritten++;
                }
            }
        });
        return new Elements(corners, attributes, edges, edgeMarkers);
    }

    /** The boundary marker of an edge. */
    private static int edgemarker(Mesh m, Behavior b, int side, int trisym) {
        if (b.usesegments()) {
            /* If there's no subsegment, the boundary marker is zero. */
            var checkmark = m.tspivot(side);
            return Mesh.ss(checkmark) == Mesh.DUMMYSUB ? 0 : m.mark(checkmark);
        }
        return Mesh.tri(trisym) == Mesh.DUMMYTRI ? 1 : 0;
    }

    /** {@code writepoly()}: write the segments. */
    private static Poly writepoly(Mesh m, Behavior b, Numbers vertices, int threads) {
        var count = m.subsegs.items;
        var base = m.subsegs.base();
        var slots = Split.of(base, m.subsegs.length, threads);
        var live = Numbers.of(slots, base, count == m.subsegs.length - base, s -> !m.deadsubseg(s));
        var segments = new int[2 * count];
        var markers = b.nobound() ? null : new int[count];
        var first = b.firstnumber();
        slots.run((k, from, to) -> {
            var written = live.before(from);
            for (var s = from; s < to; s++) {
                if (m.deadsubseg(s)) {
                    continue;
                }
                var subsegloop = Mesh.osub(s, 0);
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
        return new Poly(segments, markers);
    }

    /** {@code writeneighbors()}: write each triangle's three neighbors. "Outer space" is number -1. */
    private static int[] writeneighbors(Mesh m, Behavior b, Split slots, Numbers live) {
        var neighbors = new int[3 * m.triangles.items];
        var first = b.firstnumber();
        slots.run((k, from, to) -> {
            var written = live.before(from);
            for (var t = from; t < to; t++) {
                if (m.deadtri(t)) {
                    continue;
                }
                neighbors[3 * written] = neighborNumber(m, first, live, Mesh.otri(t, 1));
                neighbors[3 * written + 1] = neighborNumber(m, first, live, Mesh.otri(t, 2));
                neighbors[3 * written + 2] = neighborNumber(m, first, live, Mesh.otri(t, 0));
                written++;
            }
        });
        return neighbors;
    }

    private static int neighborNumber(Mesh m, int first, Numbers live, int triangle) {
        int neighbor = Mesh.tri(m.sym(triangle));
        return neighbor == Mesh.DUMMYTRI ? -1 : first + live.before(neighbor);
    }
    /** Say what is and is not being written, as the original does on the way. */
    private static void announce(Behavior b) {
        if (b.quiet()) {
            return;
        }
        System.out.println(b.nonodewritten() ? "NOT writing vertices." : "Writing vertices.");
        System.out.println(b.noelewritten() ? "NOT writing triangles." : "Writing triangles.");
        if (b.poly() || b.convex()) {
            System.out.println(b.nopolywritten() ? "NOT writing segments." : "Writing segments.");
        }
        if (b.edgesout()) {
            System.out.println("Writing edges.");
        }
        if (b.neighbors()) {
            System.out.println("Writing neighbors.");
        }
    }
}
