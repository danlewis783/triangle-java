package com.example.placeholder.triangle.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.MeshValidator;
import com.example.placeholder.triangle.contract.ScenarioFixtures;
import com.example.placeholder.triangle.contract.ScenarioFixtures.Scenario;
import com.example.placeholder.triangle.io.TriangleJson;
import com.sun.jna.Memory;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * End-to-end test of the JNA native adapter: drive each scenario's input through {@link NativeTriangleMesher} (which
 * calls the native Triangle library) and confirm the resulting mesh satisfies the full structural contract via {@link
 * MeshValidator}. This exercises the complete pipeline DTO in -> native triangulate() -> DTO out -> contract
 * validation.
 */
class NativeTriangleMesherTest {

    @TestFactory
    List<DynamicTest> nativeMeshesSatisfyTheContract() {
        NativeTriangleMesher mesher = new NativeTriangleMesher();
        List<DynamicTest> tests = new ArrayList<>();
        for (Scenario s : ScenarioFixtures.all()) {
            tests.add(
                    dynamicTest(
                            s.name,
                            () -> {
                                TriangleMesherOutput o = mesher.mesh(s.input);
                                assertThat(o.numberOfTriangles)
                                        .as("%s produced a non-empty mesh", s.name)
                                        .isGreaterThan(0);
                                assertThat(MeshValidator.validate(o, s.input))
                                        .as("contract violations for %s", s.name)
                                        .isEmpty();
                            }));
        }
        return tests;
    }

    @TestFactory
    List<DynamicTest> capturedRegressionFixturesProduceContractValidMeshes() throws URISyntaxException, IOException {
        /* The same captured-consumer fixtures the Java mesher is pinned on
        (JavaTriangleMesherTest): the fixtures' README treats native as the
        trusted baseline, so record that claim as a test. */
        NativeTriangleMesher mesher = new NativeTriangleMesher();
        URL dir = getClass().getResource("/regression");
        assertThat(dir).as("regression fixture directory on the test classpath").isNotNull();
        List<DynamicTest> tests = new ArrayList<>();
        try (Stream<Path> files = Files.list(Paths.get(dir.toURI()))) {
            files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .forEach(p ->
                            tests.add(
                                    dynamicTest(
                                            p.getFileName().toString(),
                                            () -> {
                                                TriangleMesherInput in = TriangleJson.readInput(p);
                                                TriangleMesherOutput o = mesher.mesh(in);
                                                assertThat(MeshValidator.validate(o, in))
                                                        .as("contract violations for %s", p.getFileName())
                                                        .isEmpty();
                                            })));
        }
        assertThat(tests).as("regression fixtures found").isNotEmpty();
        return tests;
    }

    @Test
    void concurrentCallsGiveTheSameMeshesAsSequentialOnes() throws Exception {
        /* The light build keeps no global state, so the adapter takes no lock.
        Many threads meshing every scenario at once must each get exactly
        the mesh a lone call gives. */
        NativeTriangleMesher mesher = new NativeTriangleMesher();
        List<Scenario> scenarios = ScenarioFixtures.all();
        List<TriangleMesherOutput> expected = new ArrayList<>();
        for (Scenario s : scenarios) {
            expected.add(mesher.mesh(s.input));
        }

        int threads = 8;
        int rounds = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<List<TriangleMesherOutput>>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(
                        pool.submit(() -> {
                            start.await();
                            List<TriangleMesherOutput> outputs = new ArrayList<>();
                            for (int r = 0; r < rounds; r++) {
                                for (Scenario s : scenarios) {
                                    outputs.add(mesher.mesh(s.input));
                                }
                            }
                            return outputs;
                        }));
            }
            start.countDown();

            for (Future<List<TriangleMesherOutput>> result : results) {
                List<TriangleMesherOutput> outputs = result.get(2, TimeUnit.MINUTES);
                for (int i = 0; i < outputs.size(); i++) {
                    Scenario s = scenarios.get(i % scenarios.size());
                    assertThat(outputs.get(i))
                            .as("concurrent mesh of %s", s.name)
                            .usingRecursiveComparison()
                            .isEqualTo(expected.get(i % scenarios.size()));
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void bindingReportsAnErrorStatusInsteadOfEndingTheProcess() {
        /* InputValidator rejects duplicate points before they reach the native
        library, so call the binding directly: three points in one place. */
        double[] points = {1, 1, 1, 1, 1, 1};
        try (Memory pointlist = new Memory((long) points.length * Double.BYTES)) {
            pointlist.write(0, points, 0, points.length);
            TriangulateIO in = new TriangulateIO();
            in.pointlist = pointlist;
            in.numberofpoints = 3;
            TriangulateIO out = new TriangulateIO();

            int status = TriangleLibrary.INSTANCE.triangulate("zQ", in, out, null);

            assertThat(status).as("TRIANGLE_EIDENTICAL from triangle.h").isEqualTo(8);
            assertThat(TriangleLibrary.INSTANCE.tristrerror(status)).contains("same location");
            assertThat(out.trianglelist).as("output left as it was").isNull();
        }
    }
}
