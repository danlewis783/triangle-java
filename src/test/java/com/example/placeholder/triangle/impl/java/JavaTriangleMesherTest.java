package com.example.placeholder.triangle.impl.java;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.TriangleMeshers;
import com.example.placeholder.triangle.contract.MeshValidator;
import com.example.placeholder.triangle.contract.ScenarioFixtures;
import com.example.placeholder.triangle.contract.ScenarioFixtures.Scenario;
import com.example.placeholder.triangle.io.TrianglePoly;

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
import java.util.stream.Stream;

/**
 * The pure-Java {@link JavaTriangleMesher} through the mesher API: every mesh satisfies the full contract, including
 * the minimum-angle bound, and is the JNA mesher's mesh. {@code ExactMatchTest} compares the port with native Triangle
 * array for array on thousands of inputs; this checks the adapter around it.
 */
class JavaTriangleMesherTest {

    private final TriangleMesher java = TriangleMeshers.javaMesher();

    /** The Java mesh, after checking that it is the JNA mesh: the comparing mesher throws on any difference. */
    private static TriangleMesherOutput meshAndCompare(TriangleMesherInput input) {
        return TriangleMeshers.comparing(TriangleMeshers.javaMesher(), TriangleMeshers.jnaMesher()).mesh(input);
    }

    @TestFactory
    List<DynamicTest> scenariosSatisfyTheFullContractAndMatchNative() {
        List<DynamicTest> tests = new ArrayList<>();
        for (Scenario s : ScenarioFixtures.all()) {
            tests.add(dynamicTest(s.name, () -> {
                TriangleMesherOutput o = meshAndCompare(s.input);
                assertThat(MeshValidator.validate(o, s.input)).as("contract violations for %s", s.name).isEmpty();
            }));
        }
        return tests;
    }

    @Test
    void refinesASliverBelowTheAngleBound() {
        /* A 4x1 rectangle: the constrained Delaunay diagonal makes a ~14 degree triangle, so a 20 degree bound
        forces refinement. */
        TriangleMesherInput in = new TriangleMesherInput();
        in.pointList = new double[] {0, 0, 4, 0, 4, 1, 0, 1};
        in.numberOfPoints = 4;
        in.segmentList = new int[] {0, 1, 1, 2, 2, 3, 3, 0};
        in.segmentMarkerList = new int[] {1, 1, 1, 1};
        in.numberOfSegments = 4;
        in.minAngleDegrees = 20;
        in.quiet = true;

        TriangleMesherOutput o = meshAndCompare(in);

        assertThat(o.numberOfTriangles).as("refinement inserted Steiner points").isGreaterThan(2);
        assertThat(MeshValidator.validate(o, in)).as("refined sliver violations").isEmpty();
    }

    @Test
    void enforcesRegionalMaxAreaWhenAttributeIsZero() {
        /* A region whose attribute is exactly 0.0, with a per-region max-area bound and no angle bound, so area is
        the only refinement trigger. */
        TriangleMesherInput in = new TriangleMesherInput();
        in.pointList = new double[] {0, 0, 1, 0, 1, 1, 0, 1};
        in.numberOfPoints = 4;
        in.segmentList = new int[] {0, 1, 1, 2, 2, 3, 3, 0};
        in.segmentMarkerList = new int[] {1, 1, 1, 1};
        in.numberOfSegments = 4;
        in.regionList = new double[] {0.5, 0.5, 0.0, 0.05}; /* attribute 0.0, max area 0.05 */
        in.numberOfRegions = 1;
        in.quiet = true;

        TriangleMesherOutput o = meshAndCompare(in);

        assertThat(o.numberOfTriangles).as("area refinement split the square below the 0.05 bound").isGreaterThan(2);
        assertThat(MeshValidator.validate(o, in)).as("zero-attribute region max-area violations").isEmpty();
    }

    @Test
    void refinesAFacetedHoleAtAHighAngleBound() {
        int holeSides = 48;
        int outerPoints = 4;
        int total = outerPoints + holeSides;
        double[] pts = new double[2 * total];
        pts[2] = 2;
        pts[4] = 2;
        pts[5] = 1;
        pts[7] = 1;
        double cx = 1.0;
        double cy = 0.5;
        double radius = 0.22;
        for (int i = 0; i < holeSides; i++) {
            double angle = 2.0 * Math.PI * i / holeSides;
            pts[2 * (outerPoints + i)] = cx + radius * Math.cos(angle);
            pts[2 * (outerPoints + i) + 1] = cy + radius * Math.sin(angle);
        }
        int segs = outerPoints + holeSides;
        int[] sl = new int[2 * segs];
        int[] mk = new int[segs];
        for (int i = 0; i < outerPoints; i++) {
            sl[2 * i] = i;
            sl[2 * i + 1] = (i + 1) % outerPoints;
            mk[i] = 1;
        }
        for (int i = 0; i < holeSides; i++) {
            int s = outerPoints + i;
            sl[2 * s] = outerPoints + i;
            sl[2 * s + 1] = outerPoints + ((i + 1) % holeSides);
            mk[s] = 2;
        }

        TriangleMesherInput in = new TriangleMesherInput();
        in.pointList = pts;
        in.numberOfPoints = total;
        in.segmentList = sl;
        in.segmentMarkerList = mk;
        in.numberOfSegments = segs;
        in.holeList = new double[] {cx, cy};
        in.numberOfHoles = 1;
        in.minAngleDegrees = 33;
        in.quiet = true;

        TriangleMesherOutput o = meshAndCompare(in);

        assertThat(MeshValidator.validate(o, in)).as("faceted-hole q=33 violations").isEmpty();
    }

    @TestFactory
    List<DynamicTest> capturedRegressionFixturesMatchNative() throws URISyntaxException, IOException {
        /* Every captured consumer input under /regression: see the fixtures' README for what each one regressed. */
        URL dir = getClass().getResource("/regression");
        assertThat(dir).as("regression fixture directory on the test classpath").isNotNull();
        List<DynamicTest> tests = new ArrayList<>();
        try (Stream<Path> files = Files.list(Paths.get(dir.toURI()))) {
            files.filter(p -> p.getFileName().toString().endsWith(".poly"))
                    .sorted()
                    .forEach(p -> tests.add(dynamicTest(p.getFileName().toString(), () -> {
                        TriangleMesherInput in = TrianglePoly.read(p);
                        TriangleMesherOutput o = meshAndCompare(in);
                        assertThat(MeshValidator.validate(o, in))
                                .as("contract violations for %s", p.getFileName())
                                .isEmpty();
                    })));
        }
        assertThat(tests).as("regression fixtures found").isNotEmpty();
        return tests;
    }
}
