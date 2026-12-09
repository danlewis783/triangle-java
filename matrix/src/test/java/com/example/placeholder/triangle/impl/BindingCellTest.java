package com.example.placeholder.triangle.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.TriangleMeshers;
import com.example.placeholder.triangle.contract.MeshValidator;
import com.example.placeholder.triangle.contract.ScenarioFixtures;
import com.example.placeholder.triangle.contract.ScenarioFixtures.Scenario;
import com.example.placeholder.triangle.fixtures.FixtureFiles;
import com.example.placeholder.triangle.io.TrianglePoly;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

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

/**
 * One cell of the test matrix: a binding to native Triangle (JNA, JNI, SWIG, or FFM) with one build of Triangle (C
 * original, C light, or Rust). JNI and SWIG bind their {@code native} methods to the first glue DLL the JVM loads, so
 * each cell runs in a JVM of its own: the build runs this class once per cell, as {@code jnaCLightTest},
 * {@code jniRustTest}, and so on, on Java 8, or on Java 25 for FFM, and names the cell in system properties:
 * <ul>
 * <li>{@code triangle.matrix.binding}: {@code jna}, {@code jni}, {@code swig}, or {@code ffm};
 * <li>{@code triangle.matrix.backend}: {@code c-original}, {@code c-light}, or {@code rust};
 * <li>{@code triangle.matrix.library}: for JNA and FFM, the library's DLL, such as {@code triangle-rust.dll};
 * <li>{@code triangle.jni.library} or {@code triangle.swig.library}: for JNI or SWIG, the binding's glue linked to the
 * library, such as {@code trianglejni-rust.dll}.
 * </ul>
 * Every scenario and captured regression fixture must give a contract-valid mesh that is the Java port's, field for
 * field. {@code ExactMatchTest} holds the port to native Triangle bit for bit, so every cell is compared with the same
 * expected mesh. Several threads must also get those meshes at once, except from C original, which keeps global state.
 * The bindings ask for no edge list, so C original's, whose order depends on where {@code malloc} puts memory, is never
 * compared. The default {@code test} task leaves this class out.
 */
@Tag("cell")
class BindingCellTest {

    private static final TriangleMesher JAVA = TriangleMeshers.javaMesher();

    private final TriangleMesher binding = binding();

    private static TriangleMesher binding() {
        String binding = property("triangle.matrix.binding");
        switch (binding) {
            case "jna":
                return TriangleMeshers.jnaMesher(Paths.get(property("triangle.matrix.library")));
            case "jni":
                property("triangle.jni.library");
                return TriangleMeshers.jniMesher();
            case "swig":
                property("triangle.swig.library");
                return TriangleMeshers.swigMesher();
            case "ffm":
                return TriangleMeshers.ffmMesher(Paths.get(property("triangle.matrix.library")));
            default:
                throw new IllegalStateException(
                        "triangle.matrix.binding is " + binding + ", not jna, jni, swig, or ffm");
        }
    }

    private static String property(String name) {
        String value = System.getProperty(name);
        if (value == null) {
            throw new IllegalStateException(name + " is not set: run this class through the build's cell tasks");
        }
        return value;
    }

    @TestFactory
    List<DynamicTest> everyInputGivesTheJavaPortsMesh() {
        List<DynamicTest> tests = new ArrayList<>();
        inputs().forEach((name, in) -> tests.add(dynamicTest(name, () -> {
            TriangleMesherOutput out = binding.mesh(in);
            assertThat(out.numberOfTriangles).as("%s produced a non-empty mesh", name).isGreaterThan(0);
            assertThat(MeshValidator.validate(out, in)).as("contract violations for %s", name).isEmpty();
            assertThat(out).as("mesh of %s", name).usingRecursiveComparison().isEqualTo(JAVA.mesh(in));
        })));
        return tests;
    }

    @Test
    void concurrentCallsGiveTheSameMeshesAsSequentialOnes() throws Exception {
        /* Neither C light nor Rust keeps global state, so no binding takes a
        lock. Many threads meshing every scenario at once must each get
        exactly the mesh a lone call gives. */
        assumeFalse(property("triangle.matrix.backend").equals("c-original"),
                "C original keeps global state, so only one thread at a time may call it");
        List<Scenario> scenarios = ScenarioFixtures.all();
        List<TriangleMesherOutput> expected = new ArrayList<>();
        for (Scenario s : scenarios) {
            expected.add(binding.mesh(s.input));
        }

        int threads = 8;
        int rounds = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<List<TriangleMesherOutput>>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(pool.submit(() -> {
                    start.await();
                    List<TriangleMesherOutput> outputs = new ArrayList<>();
                    for (int r = 0; r < rounds; r++) {
                        for (Scenario s : scenarios) {
                            outputs.add(binding.mesh(s.input));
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

    /** The scenarios and the captured regression fixtures, by name. */
    private static Map<String, TriangleMesherInput> inputs() {
        Map<String, TriangleMesherInput> inputs = new LinkedHashMap<>();
        for (Scenario s : ScenarioFixtures.all()) {
            inputs.put(s.name, s.input);
        }
        for (Path p : FixtureFiles.polyFiles("/regression")) {
            inputs.put(p.getFileName().toString(), TrianglePoly.read(p));
        }
        return inputs;
    }
}
