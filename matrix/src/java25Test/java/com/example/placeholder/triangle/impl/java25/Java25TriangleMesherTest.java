package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.TriangleMeshers;
import com.example.placeholder.triangle.contract.MeshValidator;
import com.example.placeholder.triangle.contract.ScenarioFixtures;
import com.example.placeholder.triangle.fixtures.FixtureFiles;
import com.example.placeholder.triangle.io.TrianglePoly;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The Java 25 port through the mesher API, called from Java 25: every scenario and captured regression fixture gives
 * a contract-valid mesh that is the Java 8 port's and native Triangle's, also on many threads at once.
 * {@code Java25ExactMatchTest} compares the port with native Triangle array for array on thousands of inputs; this
 * checks the adapter around it.
 */
class Java25TriangleMesherTest {

    private static final TriangleMesher JAVA25 = TriangleMeshers.java25Mesher();
    private static final TriangleMesher JAVA8 = TriangleMeshers.javaMesher();
    private static final TriangleMesher JNA = TriangleMeshers.jnaMesher();

    /** The scenarios and the captured regression fixtures, by name. */
    private static Map<String, TriangleMesherInput> inputs() {
        var inputs = new LinkedHashMap<String, TriangleMesherInput>();
        ScenarioFixtures.all().forEach(s -> inputs.put(s.name, s.input));
        for (var p : FixtureFiles.polyFiles("/regression")) {
            inputs.put(p.getFileName().toString(), TrianglePoly.read(p));
        }
        return inputs;
    }

    @TestFactory
    Stream<DynamicTest> everyInputGivesTheJava8PortsAndTheNativeMesh() {
        return inputs().entrySet().stream().map(entry -> dynamicTest(entry.getKey(), () -> {
            var name = entry.getKey();
            var in = entry.getValue();
            /* The comparing mesher throws on any difference from the native mesh. */
            var out = TriangleMeshers.comparing(JAVA25, JNA).mesh(in);
            assertThat(out.numberOfTriangles).as("%s produced a non-empty mesh", name).isGreaterThan(0);
            assertThat(MeshValidator.validate(out, in)).as("contract violations for %s", name).isEmpty();
            assertThat(out).as("mesh of %s", name).usingRecursiveComparison().isEqualTo(JAVA8.mesh(in));
        }));
    }

    @Test
    void concurrentCallsGiveTheSameMeshesAsSequentialOnes() throws Exception {
        var inputs = inputs();
        var expected = new LinkedHashMap<String, TriangleMesherOutput>();
        inputs.forEach((name, in) -> expected.put(name, JAVA25.mesh(in)));
        /* Virtual threads: many callers at once, each with its own mesh; the port's own threads are platform ones. */
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = IntStream.range(0, 8)
                    .mapToObj(_ -> executor.submit(() -> {
                        var outputs = new LinkedHashMap<String, TriangleMesherOutput>();
                        inputs.forEach((name, in) -> outputs.put(name, JAVA25.mesh(in)));
                        return outputs;
                    }))
                    .toList();
            for (var result : results) {
                result.get().forEach((name, out) -> assertThat(out)
                        .as("concurrent mesh of %s", name)
                        .usingRecursiveComparison()
                        .isEqualTo(expected.get(name)));
            }
        }
    }

}
