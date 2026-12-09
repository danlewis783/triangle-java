package com.example.placeholder.triangle.bench;

import com.example.placeholder.triangle.MeshContractException;
import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMeshers;

import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Micro-benchmark comparing the pure-Java mesher with the JNA one.
 * <p>
 * On Java 25 ({@code ./gradlew bench25}, which takes the same arguments) it also times the Java 25 port, in the columns
 * {@code java25_ms} and {@code j25/j8}, the Java 25 port's time over the Java 8 port's.
 * <p>
 * Lives in the {@code bench} source set so it is excluded from the published jar and from the test run.
 * <p>
 * Run with no arguments to benchmark the default light synthetic suite:
 * <pre>./gradlew bench</pre>
 * Pass {@code heavy} to run a heavier synthetic suite:
 * <pre>./gradlew bench --args="heavy"</pre>
 * Pass a directory of Triangle {@code .poly} inputs to benchmark real-world cases:
 * <pre>./gradlew bench --args="fixtures/src/main/resources/inputs/regression"</pre>
 * Input capture can be enabled with:
 * <pre>
 * ./gradlew bench ^
 *   -Dtriangle.captureCases=true ^
 *   -Dtriangle.captureDir=C:\temp\triangle-captures
 * </pre>
 * This is a rough wall-clock comparison, not a statistically rigorous benchmark (no JMH). The JNA time at small
 * sizes is dominated by JNA marshalling, not Triangle's compute.
 */
public final class MesherBenchmark {

    private MesherBenchmark() {}

    public static void main(String[] args) {
        Meshers m = new Meshers(
                TriangleMeshers.capturing(TriangleMeshers.javaMesher(), "java"),
                java25(),
                TriangleMeshers.capturing(TriangleMeshers.jnaMesher(), "jna"));

        if (args.length == 0) {
            runLightSyntheticCases(m);
            return;
        }

        if (args.length == 1) {
            if ("light".equalsIgnoreCase(args[0])) {
                runLightSyntheticCases(m);
                return;
            }
            if ("heavy".equalsIgnoreCase(args[0])) {
                runHeavySyntheticCases(m);
                return;
            }

            Path path = Paths.get(args[0]);
            if (Files.isDirectory(path)) {
                runPolyCases(m, path);
                return;
            }

            System.err.println("argument is neither a mode nor a directory: " + args[0]);
            printUsageAndExit();
            return;
        }

        printUsageAndExit();
    }

    /**
     * The Java 25 port's mesher, or null where it can't run: before Java 25, its artifact is not on the classpath.
     *
     * @return the Java 25 port's mesher, capturing its inputs as the others do, or null
     */
    private static @Nullable TriangleMesher java25() {
        try {
            return TriangleMeshers.capturing(TriangleMeshers.java25Mesher(), "java25");
        } catch (IllegalStateException e) {
            return null;
        }
    }

    /** The meshers a row times: the Java 8 port, the Java 25 port if it can run, and the JNA binding. */
    private static final class Meshers {
        final TriangleMesher java;
        final @Nullable TriangleMesher java25;
        final TriangleMesher jna;

        Meshers(TriangleMesher java, @Nullable TriangleMesher java25, TriangleMesher jna) {
            this.java = java;
            this.java25 = java25;
            this.jna = jna;
        }
    }

    private static void runLightSyntheticCases(Meshers m) {
        System.out.println("mode: light");
        printHeader(m);

        row(m, "cdt_50", BenchmarkInputs.square(50, 0), 10);
        row(m, "cdt_100", BenchmarkInputs.square(100, 0), 5);
        row(m, "quality_10", BenchmarkInputs.square(10, 20), 5);
        row(m, "quality_20", BenchmarkInputs.square(20, 20), 2);
        row(m, "area_0.010_q20", BenchmarkInputs.squareWithRegionArea(0, 20, 0.010), 3);
        row(m, "area_0.0075_q20", BenchmarkInputs.squareWithRegionArea(0, 20, 0.0075), 2);
    }

    private static void runHeavySyntheticCases(Meshers m) {
        System.out.println("mode: heavy");
        printHeader(m);

        row(m, "cdt_200", BenchmarkInputs.square(200, 0), 3);
        row(m, "quality_20", BenchmarkInputs.square(20, 20), 2);
        row(m, "area_0.010_q20", BenchmarkInputs.squareWithRegionArea(0, 20, 0.010), 3);
        row(m, "area_0.0075_q20", BenchmarkInputs.squareWithRegionArea(0, 20, 0.0075), 2);
        row(m, "area_0.005_q20", BenchmarkInputs.squareWithRegionArea(0, 20, 0.005), 2);
        row(m, "hole12_q20_a0.010", rectangleWithPolygonHole(12, 20, 0.010), 2);
    }

    private static void runPolyCases(Meshers m, Path dir) {
        List<BenchmarkInputs.NamedInput> cases = BenchmarkInputs.loadDirectory(dir);
        if (cases.isEmpty()) {
            System.err.println("no .poly benchmark inputs found in " + dir);
            System.exit(1);
        }

        System.out.println("mode: poly");
        System.out.println("input-dir: " + dir);
        printHeader(m);

        for (BenchmarkInputs.NamedInput c : cases) {
            row(m, c.name, c.input, repetitionsFor(c.input));
        }
    }

    private static void printHeader(Meshers m) {
        System.out.printf(
                "%-24s %8s %8s %8s %4s %12s %12s %9s",
                "case", "points", "tri", "jna_tri", "q", "java_ms", "jna_ms", "ratio");
        if (m.java25 != null) {
            System.out.printf(" %12s %9s", "java25_ms", "j25/j8");
        }
        System.out.println();
    }

    private static void printUsageAndExit() {
        System.err.println("usage:");
        System.err.println("  bench                 # default light synthetic suite");
        System.err.println("  bench light           # explicit light synthetic suite");
        System.err.println("  bench heavy           # heavier synthetic suite");
        System.err.println("  bench <input-dir>     # .poly benchmark cases");
        System.exit(2);
    }

    private static void row(Meshers m, String label, TriangleMesherInput in, int reps) {
        TriangleMesher java = m.java;
        TriangleMesher java25 = m.java25;
        TriangleMesher jna = m.jna;
        int triangles;
        try {
            triangles = java.mesh(in).numberOfTriangles;
        } catch (MeshContractException e) {
            /* The Java mesher's vertex-cap backstop fired - an aggressive bound it
            could not reach on this input. Report (with the JNA mesher's count for
            contrast) and keep benchmarking the rest instead of aborting. */
            System.out.printf(
                    "%-24s %8d %8s %8d %4.0f   java did not converge: %s%n",
                    truncate(label, 24),
                    in.numberOfPoints,
                    "-",
                    jna.mesh(in).numberOfTriangles,
                    in.minAngleDegrees,
                    e.getMessage());
            return;
        }
        int jnaTriangles = jna.mesh(in).numberOfTriangles;

        for (int i = 0; i < 2; i++) {
            /* warm-up / JIT */
            java.mesh(in);
            if (java25 != null) {
                java25.mesh(in);
            }
            jna.mesh(in);
        }

        long jt = 0;
        long j25t = 0;
        long nt = 0;
        for (int i = 0; i < reps; i++) {
            long a = System.nanoTime();
            java.mesh(in);
            jt += System.nanoTime() - a;

            if (java25 != null) {
                long c = System.nanoTime();
                java25.mesh(in);
                j25t += System.nanoTime() - c;
            }

            long b = System.nanoTime();
            jna.mesh(in);
            nt += System.nanoTime() - b;
        }

        double jm = jt / 1e6 / reps;
        double nm = nt / 1e6 / reps;
        double ratio = nm == 0.0 ? Double.NaN : jm / nm;

        System.out.printf(
                "%-24s %8d %8d %8d %4.0f %12.3f %12.3f %9.1f",
                truncate(label, 24), in.numberOfPoints, triangles, jnaTriangles, in.minAngleDegrees, jm, nm, ratio);
        if (java25 != null) {
            double j25m = j25t / 1e6 / reps;
            System.out.printf(" %12.3f %9.2f", j25m, jm == 0.0 ? Double.NaN : j25m / jm);
        }
        System.out.println();
    }

    private static int repetitionsFor(TriangleMesherInput in) {
        boolean hasAreaConstraint = hasPositiveRegionMaxArea(in);
        boolean hasHole = in.numberOfHoles > 0;

        if (hasHole && hasAreaConstraint) {
            return 2;
        }

        if (hasAreaConstraint) {
            if (in.minAngleDegrees >= 28) {
                return 2;
            }
            if (in.numberOfPoints <= 10) {
                return 3;
            }
            return 2;
        }

        if (in.minAngleDegrees > 0) {
            if (in.numberOfPoints <= 20) {
                return 5;
            }
            return 2;
        }

        if (in.numberOfPoints <= 20) {
            return 50;
        }
        if (in.numberOfPoints <= 50) {
            return 10;
        }
        if (in.numberOfPoints <= 100) {
            return 5;
        }
        return 3;
    }

    private static boolean hasPositiveRegionMaxArea(TriangleMesherInput in) {
        if (in.regionList == null) {
            return false;
        }
        for (int r = 0; r < in.numberOfRegions; r++) {
            if (in.regionList[4 * r + 3] > 0) {
                return true;
            }
        }
        return false;
    }

    private static String truncate(String s, int width) {
        if (s.length() <= width) {
            return s;
        }
        if (width <= 3) {
            return s.substring(0, width);
        }
        return s.substring(0, width - 3) + "...";
    }

    /**
     * Rectangle-with-hole synthetic case for medium-heavy development work.
     * <p>
     * The outer domain is a simple rectangle, and the hole is a regular polygon centred inside it. This gives a
     * controllable amount of boundary and hole complexity without the hundreds of points in the captured real-world
     * case.
     * <p>
     * A single region seed in the solid applies the area constraint to the remaining meshed domain outside the hole.
     */
    private static TriangleMesherInput rectangleWithPolygonHole(int holeSides, double q, double maxArea) {
        if (holeSides < 3) {
            throw new IllegalArgumentException("holeSides must be at least 3");
        }

        TriangleMesherInput.Builder b = TriangleMesherInput.builder();
        int p0 = b.point(0, 0);
        int p1 = b.point(2, 0);
        int p2 = b.point(2, 1);
        int p3 = b.point(0, 1);
        b.segment(p0, p1, 1).segment(p1, p2, 1).segment(p2, p3, 1).segment(p3, p0, 1);

        double cx = 1.0;
        double cy = 0.5;
        double radius = 0.22;
        int firstHolePoint = -1;
        int prev = -1;
        for (int i = 0; i < holeSides; i++) {
            double angle = 2.0 * Math.PI * i / holeSides;
            int p = b.point(cx + radius * Math.cos(angle), cy + radius * Math.sin(angle));
            if (prev >= 0) {
                b.segment(prev, p, 2);
            } else {
                firstHolePoint = p;
            }
            prev = p;
        }
        b.segment(prev, firstHolePoint, 2);

        return b.hole(cx, cy).region(1.65, 0.75, 1.0, maxArea).minAngleDegrees(q).build();
    }
}
