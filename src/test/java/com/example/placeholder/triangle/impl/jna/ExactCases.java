package com.example.placeholder.triangle.impl.jna;

import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.impl.java.Triangle;
import com.example.placeholder.triangle.io.TrianglePoly;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The inputs {@link ExactMatchTest} gives both the Java port and native Triangle: the case families of the Rust port's
 * differential test (clouds of points, star-shaped PSLGs, and PSLGs on a lattice, under many switch strings), and the
 * regression {@code .poly} files under the switches this project and its consumer pass.
 */
final class ExactCases {

    /** One input and the switches to triangulate it with. */
    static final class Case {

        final String group;
        final String name;
        final String switches;
        final Triangle.Input input;

        Case(String group, String name, String switches, Triangle.Input input) {
            this.group = group;
            this.name = name;
            this.switches = switches;
            this.input = input;
        }
    }

    private static final String[] CLOUD_SWITCHES = {
        "zQ",
        "zQen",
        "Qen",
        "zQjen",
        "zQlen",
        "zQcen",
        "zQcenB",
        "zQNEPen",
        "zQq",
        "zQqen",
        "zQa0.01en",
        "zQcq25a0.02enS300",
        "zQXen",
        "zQjqen",
    };

    private static final String[] PSLG_SWITCHES = {
        "pzQen",
        "pQen",
        "pzQcen",
        "pzQjen",
        "pzQqen",
        "pzQq28en",
        "pzQa0.005en",
        "pzQqa0.01en",
        "pzQAen",
        "pzQAaqen",
        "pzQaen",
        "pzQqYen",
        "pzQqYYen",
        "pzQqS40en",
        "pzQOen",
        "pzQBen",
        "pzQPen",
        "pzQNEen",
        "pzQXqen",
        "pzQlqen",
        "pzQjqa0.02en",
        "pzQcqAaen",
    };

    /** The switches the consumer passes, and those this project's native bindings pass for an input with regions. */
    private static final String[] POLY_SWITCHES = {"apqAQzn", "apq33.0AQzn", "pq20.0AanzQ", "pq33.0AanzQ", "pnzQ"};

    private static final String[] POLY_DIRS = {
        "src/test/resources/regression", "src/bench/resources/inputs/regression"
    };

    private ExactCases() {}

    static List<Case> all() {
        List<Case> cases = new ArrayList<>();
        int[] cloudSizes = {3, 4, 5, 7, 12, 40, 150, 700, 3000};
        for (int round = 0; round < cloudSizes.length; round++) {
            int n = cloudSizes[round];
            for (int flavor = 0; flavor < 4; flavor++) {
                for (int seed = 0; seed < 3; seed++) {
                    for (String switches : CLOUD_SWITCHES) {
                        /* Quality refinement of far-apart tight clusters is slow and adds nothing the other flavors
                        don't cover. */
                        if (flavor == 3 && (switches.contains("q") || switches.contains("a"))) {
                            continue;
                        }
                        Triangle.Input input = cloud(seed + 10L * round, n, flavor);
                        String name = "cloud flavor=" + flavor + " n=" + n + " seed=" + seed + " " + switches;
                        cases.add(new Case("cloud " + switches, name, switches, input));
                    }
                }
            }
        }
        int[] interiors = {0, 1, 4, 15, 60, 400, 2500};
        for (int round = 0; round < interiors.length; round++) {
            int interior = interiors[round];
            for (int flavor = 0; flavor < 4; flavor++) {
                for (int seed = 0; seed < 4; seed++) {
                    for (String switches : PSLG_SWITCHES) {
                        Triangle.Input input = pslg(seed + 10L * round, interior, flavor);
                        if (!switches.contains("z")) {
                            numberFrom(input, 1);
                        }
                        String effective = switches;
                        /* Crossing segments can meet at tiny angles, where refinement may not terminate; bound it. */
                        if (flavor % 4 >= 2
                                && (switches.contains("q") || switches.contains("a"))
                                && !switches.contains("S")) {
                            effective += "S2000";
                        }
                        String name =
                                "pslg flavor=" + flavor + " interior=" + interior + " seed=" + seed + " " + effective;
                        cases.add(new Case("pslg " + switches, name, effective, input));
                    }
                }
            }
        }
        for (int n : new int[] {3, 6, 20, 80, 400}) {
            for (int seed = 0; seed < 6; seed++) {
                for (String switches : PSLG_SWITCHES) {
                    Triangle.Input input = lattice(seed, n);
                    if (!switches.contains("z")) {
                        numberFrom(input, 1);
                    }
                    String effective = switches;
                    if ((switches.contains("q") || switches.contains("a")) && !switches.contains("S")) {
                        effective += "S2000";
                    }
                    String name = "lattice n=" + n + " seed=" + seed + " " + effective;
                    cases.add(new Case("lattice " + switches, name, effective, input));
                }
            }
        }
        /* Every vertex in one place. */
        Triangle.Input identical = new Triangle.Input();
        identical.points = new double[] {1.5, -2.0, 1.5, -2.0, 1.5, -2.0, 1.5, -2.0, 1.5, -2.0};
        cases.add(new Case("identical", "identical zQen", "zQen", identical));
        /* Big enough for the triangle pool to spill into further blocks during refinement, which changes how point
        location samples triangles. */
        String[] largeSwitches = {"pzQqa0.00002en", "zQqa0.00001en", "pzQAaqen"};
        for (int seed = 1; seed <= 3; seed++) {
            String switches = largeSwitches[seed - 1];
            cases.add(new Case("large", "large seed=" + seed + " " + switches, switches, pslg(900 + seed, 6000, 1)));
        }
        for (Path file : polyFiles()) {
            for (String switches : POLY_SWITCHES) {
                cases.add(new Case("poly " + switches, file.getFileName() + " " + switches, switches, poly(file)));
            }
        }
        return cases;
    }

    private static List<Path> polyFiles() {
        List<Path> files = new ArrayList<>();
        for (String dir : POLY_DIRS) {
            try (Stream<Path> listing = Files.list(Paths.get(dir))) {
                files.addAll(listing.filter(p -> p.toString().endsWith(".poly"))
                        .sorted()
                        .collect(Collectors.toList()));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return files;
    }

    private static Triangle.Input poly(Path file) {
        TriangleMesherInput in = TrianglePoly.read(file);
        Triangle.Input input = new Triangle.Input();
        input.points = Arrays.copyOf(in.pointList, 2 * in.numberOfPoints);
        if (in.segmentList != null) {
            input.segments = Arrays.copyOf(in.segmentList, 2 * in.numberOfSegments);
            if (in.segmentMarkerList != null) {
                input.segmentMarkers = Arrays.copyOf(in.segmentMarkerList, in.numberOfSegments);
            }
        }
        if (in.holeList != null) {
            input.holes = Arrays.copyOf(in.holeList, 2 * in.numberOfHoles);
        }
        if (in.regionList != null) {
            input.regions = Arrays.copyOf(in.regionList, 4 * in.numberOfRegions);
        }
        return input;
    }

    /** Renumber the segments for switch strings without {@code z}. */
    private static void numberFrom(Triangle.Input input, int firstnumber) {
        for (int i = 0; i < input.segments.length; i++) {
            input.segments[i] += firstnumber;
        }
    }

    private static void addAttributesAndMarkers(Triangle.Input input, Rng rng) {
        int n = input.points.length / 2;
        input.numPointAttributes = rng.below(3);
        input.pointAttributes = new double[n * input.numPointAttributes];
        for (int i = 0; i < input.pointAttributes.length; i++) {
            input.pointAttributes[i] = rng.range(-5.0, 5.0);
        }
        if (rng.chance(0.5)) {
            int[] markers = new int[n];
            for (int i = 0; i < n; i++) {
                markers[i] = rng.below(4);
            }
            input.pointMarkers = markers;
        }
    }

    /** A cloud of points with no segments. */
    private static Triangle.Input cloud(long seed, int n, int flavor) {
        Rng rng = new Rng(seed * 31 + flavor);
        double[] points = new double[2 * n];
        for (int i = 0; i < n; i++) {
            double x;
            double y;
            switch (flavor) {
                case 0:
                    /* Uniform in the unit square. */
                    x = rng.unit();
                    y = rng.unit();
                    break;
                case 1: {
                    /* A coarse integer lattice: duplicates, collinear and cocircular points galore. */
                    int side = Math.max((int) Math.sqrt(n), 2);
                    x = rng.below(side);
                    y = rng.below(side);
                    break;
                }
                case 2:
                    /* On a circle, plus the occasional interior point. */
                    if (i % 7 == 6) {
                        x = rng.range(-0.5, 0.5);
                        y = rng.range(-0.5, 0.5);
                    } else {
                        double angle = rng.range(0.0, 2 * Math.PI);
                        x = StrictMath.cos(angle);
                        y = StrictMath.sin(angle);
                    }
                    break;
                default: {
                    /* Tight clusters far apart. */
                    double cx = rng.below(4) * 1000.0;
                    double cy = rng.below(4) * 1000.0;
                    x = cx + rng.range(-1e-3, 1e-3);
                    y = cy + rng.range(-1e-3, 1e-3);
                    break;
                }
            }
            points[2 * i] = x;
            points[2 * i + 1] = y;
        }
        Triangle.Input input = new Triangle.Input();
        input.points = points;
        addAttributesAndMarkers(input, rng);
        return input;
    }

    /** Growable lists of the parts of a PSLG. */
    private static final class Pslg {

        double[] points = new double[64];
        int pointCount;
        int[] segments = new int[64];
        int segmentCount;
        double[] holes = new double[0];
        double[] regions = new double[0];

        void point(double x, double y) {
            if (2 * pointCount + 2 > points.length) {
                points = Arrays.copyOf(points, 2 * points.length);
            }
            points[2 * pointCount] = x;
            points[2 * pointCount + 1] = y;
            pointCount++;
        }

        void segment(int a, int b) {
            if (2 * segmentCount + 2 > segments.length) {
                segments = Arrays.copyOf(segments, 2 * segments.length);
            }
            segments[2 * segmentCount] = a;
            segments[2 * segmentCount + 1] = b;
            segmentCount++;
        }

        void hole(double x, double y) {
            holes = Arrays.copyOf(holes, holes.length + 2);
            holes[holes.length - 2] = x;
            holes[holes.length - 1] = y;
        }

        void region(double x, double y, double attribute, double area) {
            regions = Arrays.copyOf(regions, regions.length + 4);
            regions[regions.length - 4] = x;
            regions[regions.length - 3] = y;
            regions[regions.length - 2] = attribute;
            regions[regions.length - 1] = area;
        }

        /** A star-shaped polygon about (cx, cy), counterclockwise. */
        void star(Rng rng, double cx, double cy, double inner, double outer, int corners) {
            int first = pointCount;
            double[] angles = new double[corners];
            for (int i = 0; i < corners; i++) {
                angles[i] = rng.range(0.0, 2 * Math.PI);
            }
            Arrays.sort(angles);
            for (double angle : angles) {
                double radius = rng.range(inner, outer);
                point(cx + radius * StrictMath.cos(angle), cy + radius * StrictMath.sin(angle));
            }
            for (int i = 0; i < corners; i++) {
                segment(first + i, first + (i + 1) % corners);
            }
        }

        Triangle.Input input(Rng rng, boolean segmentMarkers) {
            Triangle.Input input = new Triangle.Input();
            input.points = Arrays.copyOf(points, 2 * pointCount);
            input.segments = Arrays.copyOf(segments, 2 * segmentCount);
            if (segmentMarkers) {
                int[] markers = new int[segmentCount];
                for (int i = 0; i < segmentCount; i++) {
                    markers[i] = rng.below(5);
                }
                input.segmentMarkers = markers;
            }
            input.holes = holes;
            input.regions = regions;
            return input;
        }
    }

    /** A star polygon, interior points, and optionally a hole, crossing interior segments, and regions. */
    private static Triangle.Input pslg(long seed, int interior, int flavor) {
        Rng rng = new Rng(seed * 131 + flavor + 7);
        Pslg g = new Pslg();
        g.star(rng, 0.0, 0.0, 0.6, 1.0, 3 + rng.below(12));

        if (flavor % 2 == 1) {
            g.star(rng, 0.05, -0.05, 0.1, 0.25, 3 + rng.below(6));
            g.hole(0.05, -0.05);
            if (rng.chance(0.3)) {
                /* A hole point outside the mesh must be ignored. */
                g.hole(7.0, 7.0);
            }
        }

        int firstinterior = g.pointCount;
        for (int i = 0; i < interior; i++) {
            /* Some of these land outside the polygon or inside the hole and are eaten along with their triangles. */
            g.point(rng.range(-0.9, 0.9), rng.range(-0.9, 0.9));
        }

        if (flavor % 4 >= 2 && interior >= 2) {
            /* Interior segments between random points. They may cross each other and the boundaries, which forces
            intersection vertices. */
            int count = 1 + rng.below(1 + interior / 8);
            for (int i = 0; i < count; i++) {
                int a = firstinterior + rng.below(interior);
                int b = firstinterior + rng.below(interior);
                g.segment(a, b);
            }
            if (rng.chance(0.3)) {
                /* An invalid endpoint and a degenerate segment draw warnings and are skipped. */
                g.segment(-3, 0);
                g.segment(1, 1);
            }
        }

        boolean segmentMarkers = rng.chance(0.7);
        Triangle.Input input = g.input(rng, segmentMarkers);
        int regions = rng.below(3);
        for (int i = 0; i < regions; i++) {
            double x = rng.range(-0.5, 0.5);
            double y = rng.range(-0.5, 0.5);
            double area = rng.chance(0.3) ? -1.0 : rng.range(0.002, 0.05);
            g.region(x, y, rng.range(1.0, 9.0), area);
        }
        input.regions = g.regions;
        addAttributesAndMarkers(input, rng);
        return input;
    }

    /**
     * A PSLG whose vertices lie on a coarse integer lattice, with segments between random pairs of them: duplicate
     * vertices, segments through vertices, overlapping, repeated, and crossing segments.
     */
    private static Triangle.Input lattice(long seed, int n) {
        Rng rng = new Rng(seed * 977 + n + 3);
        Pslg g = new Pslg();
        int side = Math.max((int) Math.sqrt(n), 2) + 1;
        for (int i = 0; i < n; i++) {
            g.point(rng.below(side), rng.below(side));
        }
        for (int i = 0; i < 1 + n / 3; i++) {
            g.segment(rng.below(n), rng.below(n));
        }
        boolean segmentMarkers = rng.chance(0.7);
        Triangle.Input input = g.input(rng, segmentMarkers);
        int extras = rng.below(3);
        for (int i = 0; i < extras; i++) {
            double x = rng.range(0.0, side);
            double y = rng.range(0.0, side);
            if (rng.chance(0.5)) {
                g.hole(x, y);
            } else {
                g.region(x, y, rng.range(1.0, 9.0), rng.range(0.05, 2.0));
            }
        }
        input.holes = g.holes;
        input.regions = g.regions;
        addAttributesAndMarkers(input, rng);
        return input;
    }

    /** xorshift64*: small, deterministic, and good enough to scatter points. */
    private static final class Rng {

        private long state;

        Rng(long seed) {
            state = seed * 0x9E3779B97F4A7C15L | 1;
        }

        long next() {
            state ^= state >>> 12;
            state ^= state << 25;
            state ^= state >>> 27;
            return state * 0x2545F4914F6CDD1DL;
        }

        /** Uniform in [0, 1). */
        double unit() {
            return (next() >>> 11) / (double) (1L << 53);
        }

        double range(double low, double high) {
            return low + (high - low) * unit();
        }

        int below(int n) {
            return (int) Long.remainderUnsigned(next(), n);
        }

        boolean chance(double probability) {
            return unit() < probability;
        }
    }
}
