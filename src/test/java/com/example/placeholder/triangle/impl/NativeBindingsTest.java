package com.example.placeholder.triangle.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicContainer.dynamicContainer;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.TriangleMeshers;
import com.example.placeholder.triangle.contract.MeshValidator;
import com.example.placeholder.triangle.contract.ScenarioFixtures;
import com.example.placeholder.triangle.contract.ScenarioFixtures.Scenario;
import com.example.placeholder.triangle.io.TriangleJson;

import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * End-to-end tests of the bindings to the native Triangle library (JNA, JNI, and SWIG): drive each scenario's input,
 * and each captured regression fixture, through every binding and confirm the mesh satisfies the full structural
 * contract via {@link MeshValidator}. This exercises each complete pipeline: DTO in -> native triangulate() -> DTO out
 * -> contract validation.
 * <p>
 * All three bindings call the same C code with the same switches, so beyond the contract their meshes must be equal,
 * field for field. The binding-level checks (the raw status of a failing call) are in each binding's own test.
 */
class NativeBindingsTest {

    private static final Map<String, TriangleMesher> BINDINGS = bindings();

    private static Map<String, TriangleMesher> bindings() {
        Map<String, TriangleMesher> bindings = new LinkedHashMap<>();
        bindings.put("jna", TriangleMeshers.jnaMesher());
        bindings.put("jni", TriangleMeshers.jniMesher());
        bindings.put("swig", TriangleMeshers.swigMesher());
        return bindings;
    }

    @TestFactory
    List<DynamicContainer> scenarioMeshesSatisfyTheContract() {
        List<DynamicContainer> containers = new ArrayList<>();
        BINDINGS.forEach((name, mesher) -> {
            List<DynamicTest> tests = new ArrayList<>();
            for (Scenario s : ScenarioFixtures.all()) {
                tests.add(dynamicTest(s.name, () -> {
                    TriangleMesherOutput o = mesher.mesh(s.input);
                    assertThat(o.numberOfTriangles)
                            .as("%s produced a non-empty mesh", s.name)
                            .isGreaterThan(0);
                    assertThat(MeshValidator.validate(o, s.input))
                            .as("contract violations for %s", s.name)
                            .isEmpty();
                }));
            }
            containers.add(dynamicContainer(name, tests));
        });
        return containers;
    }

    @TestFactory
    List<DynamicContainer> capturedRegressionFixturesProduceContractValidMeshes()
            throws URISyntaxException, IOException {
        /* The same captured-consumer fixtures the Java mesher is pinned on
        (JavaTriangleMesherTest): the fixtures' README treats the JNA mesher as the
        trusted baseline, so record that claim as a test, for every binding. */
        List<Path> fixtures = regressionFixtures();
        List<DynamicContainer> containers = new ArrayList<>();
        BINDINGS.forEach((name, mesher) -> {
            List<DynamicTest> tests = new ArrayList<>();
            for (Path p : fixtures) {
                tests.add(dynamicTest(p.getFileName().toString(), () -> {
                    TriangleMesherInput in = TriangleJson.readInput(p);
                    TriangleMesherOutput o = mesher.mesh(in);
                    assertThat(MeshValidator.validate(o, in))
                            .as("contract violations for %s", p.getFileName())
                            .isEmpty();
                }));
            }
            containers.add(dynamicContainer(name, tests));
        });
        return containers;
    }

    @TestFactory
    List<DynamicContainer> everyBindingGivesTheJnaMesh() throws URISyntaxException, IOException {
        Map<String, TriangleMesherInput> inputs = new LinkedHashMap<>();
        for (Scenario s : ScenarioFixtures.all()) {
            inputs.put(s.name, s.input);
        }
        for (Path p : regressionFixtures()) {
            inputs.put(p.getFileName().toString(), TriangleJson.readInput(p));
        }
        TriangleMesher jna = BINDINGS.get("jna");
        List<DynamicContainer> containers = new ArrayList<>();
        BINDINGS.forEach((name, mesher) -> {
            if (mesher == jna) {
                return;
            }
            List<DynamicTest> tests = new ArrayList<>();
            inputs.forEach((inputName, in) -> tests.add(dynamicTest(inputName, () ->
                    assertThat(mesher.mesh(in))
                            .as("%s mesh of %s", name, inputName)
                            .usingRecursiveComparison()
                            .isEqualTo(jna.mesh(in)))));
            containers.add(dynamicContainer(name, tests));
        });
        return containers;
    }

    @TestFactory
    List<DynamicTest> concurrentCallsGiveTheSameMeshesAsSequentialOnes() {
        /* The light build keeps no global state, so no binding takes a lock.
        Many threads meshing every scenario at once must each get exactly
        the mesh a lone call gives. */
        return BINDINGS.entrySet().stream()
                .map(e -> dynamicTest(e.getKey(), () -> assertConcurrentMeshesMatch(e.getValue())))
                .collect(Collectors.toList());
    }

    private static void assertConcurrentMeshesMatch(TriangleMesher mesher) throws Exception {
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

    private static List<Path> regressionFixtures() throws URISyntaxException, IOException {
        URL dir = NativeBindingsTest.class.getResource("/regression");
        assertThat(dir).as("regression fixture directory on the test classpath").isNotNull();
        try (Stream<Path> files = Files.list(Paths.get(dir.toURI()))) {
            List<Path> fixtures = files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .collect(Collectors.toList());
            assertThat(fixtures).as("regression fixtures found").isNotEmpty();
            return fixtures;
        }
    }
}
