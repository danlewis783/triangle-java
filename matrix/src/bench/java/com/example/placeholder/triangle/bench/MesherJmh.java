package com.example.placeholder.triangle.bench;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.TriangleMeshers;
import com.example.placeholder.triangle.fixtures.FixtureFiles;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * JMH benchmark of the pure-Java meshers (the Java 8 port and, on Java 25, the Java 25 port) against the bindings to the
 * native Triangle library (JNA, JNI, and SWIG) across a size sweep, with proper warmup, JVM forks and variance - the statistically rigorous companion to the rough
 * wall-clock {@link MesherBenchmark}. The three bindings run the same C code, so their difference is the cost of each
 * way of crossing into it.
 * <p>
 * The {@code scenario} sweep spans the distinct cost regimes so each shows as its own curve rather than a single
 * small-mesh point:
 * <ul>
 *   <li>{@code cdt-*k}: construction only (Delaunay + constrained recovery, no refinement) at growing random-point
 *       counts;
 *   <li>{@code cdt-grid-50k}: construction over an integer lattice, where collinear/cocircular predicate ties are the
 *       common case - the stress test for the exact-fallback predicate path and the T-junction normalization, which
 *       random clouds almost never reach;
 *   <li>{@code qual-*}: the Ruppert refinement kernel at growing triangle counts (smaller max-area =&gt; more Steiner
 *       points). This path runs the hot coordinate-access loop the most, so it is where a vertex-store representation
 *       change is most visible; {@code qual-200k-q30} refines 200,000 scattered points at 30 degrees, where the
 *       triangles refinement visits one after another lie far apart in memory;
 *   <li>{@code ref-*-q33}: captured regression inputs at a hard angle bound (the fixtures' {@code /inputs/regression}):
 *       {@code ref-hole-q33} is the documented fine-hole case (segment splits + hole carving), {@code ref-circle-q33} a
 *       256-gon circle (nearly cocircular boundary), and {@code ref-rings-q33} two circles 0.01 apart (a thin annulus
 *       whose segment-split cascade is the encroachment stress case).
 * </ul>
 * Run all of it with {@code ./gradlew jmh}, or filter and tune, e.g. {@code ./gradlew jmh --args="qual -f 1 -prof gc"}.
 * The forked JVM is Java 8 (the artifact target), and the Java 25 port is left out; {@code ./gradlew jmh25} measures on
 * Java 25, the Java 25 port included.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class MesherJmh {

    @Param({
        "cdt-1k",
        "cdt-10k",
        "cdt-50k",
        "cdt-500k",
        "cdt-grid-50k",
        "qual-a1e-2",
        "qual-a1e-3",
        "qual-a1e-4",
        "qual-a1e-5",
        "qual-a1e-6",
        "qual-200k-q30",
        "ref-hole-q33",
        "ref-circle-q33",
        "ref-rings-q33"
    })
    public String scenario;

    private TriangleMesher java;
    private TriangleMesher java25;
    private TriangleMesher jna;
    private TriangleMesher jni;
    private TriangleMesher swig;
    private TriangleMesherInput input;

    @Setup(Level.Trial)
    public void setUp() {
        java = TriangleMeshers.javaMesher();
        try {
            java25 = TriangleMeshers.java25Mesher();
        } catch (IllegalStateException e) {
            // Before Java 25 the port is not on the classpath; only its benchmark fails.
            java25 = in -> {
                throw e;
            };
        }
        jna = TriangleMeshers.jnaMesher();
        jni = TriangleMeshers.jniMesher();
        swig = TriangleMeshers.swigMesher();
        input = build(scenario);
    }

    private static final String REGRESSION_DIR = "/inputs/regression/";

    static TriangleMesherInput build(String scenario) {
        switch (scenario) {
            case "cdt-1k":
                return BenchmarkInputs.square(1_000, 0);
            case "cdt-10k":
                return BenchmarkInputs.square(10_000, 0);
            case "cdt-50k":
                return BenchmarkInputs.square(50_000, 0);
            case "cdt-500k":
                return BenchmarkInputs.square(500_000, 0);
            case "cdt-grid-50k":
                return BenchmarkInputs.grid(224);
            case "qual-a1e-2":
                return BenchmarkInputs.squareWithRegionArea(0, 20, 1e-2);
            case "qual-a1e-3":
                return BenchmarkInputs.squareWithRegionArea(0, 20, 1e-3);
            case "qual-a1e-4":
                return BenchmarkInputs.squareWithRegionArea(0, 20, 1e-4);
            case "qual-a1e-5":
                return BenchmarkInputs.squareWithRegionArea(0, 20, 1e-5);
            case "qual-a1e-6":
                return BenchmarkInputs.squareWithRegionArea(0, 20, 1e-6);
            case "qual-200k-q30":
                return BenchmarkInputs.square(200_000, 30);
            case "ref-hole-q33":
                return regression("rectangle-solid-with-hole.poly");
            case "ref-circle-q33":
                return regression("circle-256gon-r1.poly");
            case "ref-rings-q33":
                return regression("circles-r0p51-r0p5.poly");
            default:
                throw new IllegalArgumentException("unknown scenario: " + scenario);
        }
    }

    private static TriangleMesherInput regression(String file) {
        return BenchmarkInputs.fromPoly(FixtureFiles.resource(REGRESSION_DIR + file));
    }

    @Benchmark
    public TriangleMesherOutput java() {
        return java.mesh(input);
    }

    @Benchmark
    public TriangleMesherOutput java25() {
        return java25.mesh(input);
    }

    @Benchmark
    public TriangleMesherOutput jna() {
        return jna.mesh(input);
    }

    @Benchmark
    public TriangleMesherOutput jni() {
        return jni.mesh(input);
    }

    @Benchmark
    public TriangleMesherOutput swig() {
        return swig.mesh(input);
    }
}
