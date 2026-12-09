package com.example.placeholder.triangle.bench;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMeshers;

/**
 * Profiling workload: loops the pure-Java {@link TriangleMesher} over one scenario so a profiler (JFR via the {@code
 * profile} Gradle task, or any attached sampler) sees nothing but the Java mesher - no JNA runs, no harness noise.
 * Scenario names match {@link MesherJmh}'s.
 * <p>
 * Usage: {@code ./gradlew profile --args="ref-rings-q33 30"} (scenario, seconds; both optional - defaults below).
 * The recording lands in {@code matrix/build/jfr/<scenario>.jfr}.
 */
public final class ProfileDriver {

    private ProfileDriver() {}

    public static void main(String[] args) {
        String scenario = args.length > 0 ? args[0] : "ref-rings-q33";
        long seconds = args.length > 1 ? Long.parseLong(args[1]) : 30;

        TriangleMesher mesher = TriangleMeshers.javaMesher();
        TriangleMesherInput input = MesherJmh.build(scenario);

        long warmupEnd = System.nanoTime() + 5_000_000_000L; /* 5 s JIT warmup */
        int meshes = 0;
        while (System.nanoTime() < warmupEnd) {
            mesher.mesh(input);
            meshes++;
        }
        System.out.println("warmup done: " + meshes + " meshes; profiling " + scenario + " for " + seconds + " s");

        long end = System.nanoTime() + seconds * 1_000_000_000L;
        meshes = 0;
        int triangles = 0;
        while (System.nanoTime() < end) {
            triangles = mesher.mesh(input).numberOfTriangles;
            meshes++;
        }
        System.out.println("profiled: " + meshes + " meshes, " + triangles + " triangles each");
    }
}
