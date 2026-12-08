package com.example.placeholder.triangle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.placeholder.triangle.contract.MeshComparison;
import com.example.placeholder.triangle.contract.MeshValidator;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

final class ComparingTriangleMesherTest {

    @Test
    void javaAndNativeProduceTheSameUnrefinedTriangle() {
        TriangleMesherInput.Builder builder = TriangleMesherInput.builder();
        int a = builder.point(0, 0);
        int b = builder.point(3, 0);
        int c = builder.point(0, 2);
        TriangleMesherInput input =
                builder.segment(a, b, 5).segment(b, c, 6).segment(c, a, 7).region(0.5, 0.5, 42, -1).build();

        TriangleMesher mesher = TriangleMeshers.comparing(TriangleMeshers.javaMesher(), TriangleMeshers.nativeMesher());
        // Repeated calls exercise deterministic release and reuse of native resources.
        for (int i = 0; i < 10; i++) {
            TriangleMesherOutput output = mesher.mesh(input);
            assertThat(output).as("comparison %s output", i).isNotNull();
            assertThat(output.numberOfTriangles).as("comparison %s triangle count", i).isEqualTo(1);
            assertThat(output.triangleAttributeList).as("comparison %s region", i).containsExactly(42);
        }
    }

    @Test
    void javaAndNativeProduceTheSameAsymmetricQuadrilateral() {
        TriangleMesherInput.Builder builder = TriangleMesherInput.builder();
        builder.point(0, 0);
        builder.point(3, 0);
        builder.point(3, 1);
        builder.point(0, 2);
        TriangleMesherInput input =
                builder.segment(0, 1, 1)
                        .segment(1, 2, 1)
                        .segment(2, 3, 1)
                        .segment(3, 0, 1)
                        .region(0.5, 0.5, 42, -1)
                        .build();

        TriangleMesherOutput output =
                TriangleMeshers.comparing(TriangleMeshers.javaMesher(), TriangleMeshers.nativeMesher()).mesh(input);

        assertThat(output).as("compared quadrilateral").isNotNull().returns(2, mesh -> mesh.numberOfTriangles);
    }

    @Test
    void ignoresNodeTriangleCornerAndSegmentOrdering() {
        TriangleMesherOutput original = square();
        TriangleMesherOutput reordered = new TriangleMesherOutput();
        reordered.numberOfPoints = 4;
        reordered.numberOfTriangles = 2;
        reordered.numberOfSegments = 4;
        reordered.pointList = new double[] {1, 1, 0, 0, 0, 1, 1, 0};
        reordered.triangleList = new int[] {2, 1, 0, 3, 0, 1};
        reordered.triangleAttributeList = new double[] {42, 42};
        reordered.neighborList = new int[] {1, -1, -1, 0, -1, -1};
        reordered.segmentList = new int[] {1, 2, 2, 0, 0, 3, 3, 1};
        reordered.segmentMarkerList = new int[] {1, 1, 1, 1};

        assertThat(MeshValidator.validate(original, squareInput())).isEmpty();
        assertThat(MeshValidator.validate(reordered, squareInput())).isEmpty();
        assertThat(MeshComparison.compare(original, reordered)).isEmpty();
        assertThat(TriangleMeshers.comparing(input -> original, input -> reordered).mesh(squareInput()))
                .isSameAs(original);
    }

    @Test
    void reportsDifferentValidDiagonalAndKeepsPrimaryInLoggingMode() {
        TriangleMesherOutput original = square();
        TriangleMesherOutput different = square();
        different.triangleList = new int[] {0, 1, 3, 1, 2, 3};
        different.neighborList = new int[] {1, -1, -1, -1, 0, -1};
        assertThat(MeshValidator.validate(different, squareInput())).isEmpty();
        List<String> differences = new ArrayList<>();

        TriangleMesherOutput result =
                TriangleMeshers.comparing(input -> original, input -> different, differences::addAll)
                        .mesh(squareInput());

        assertThat(result).isSameAs(original);
        assertThat(differences).anyMatch(message -> message.startsWith("triangles/regions:"));
        assertThatThrownBy(() -> TriangleMeshers.comparing(input -> original, input -> different).mesh(squareInput()))
                .isInstanceOf(MeshContractException.class)
                .hasMessageContaining("mesher outputs differ");
    }

    @Test
    void reportsInvalidReferenceEvenWhenPrimaryIsValid() {
        TriangleMesherOutput original = square();
        TriangleMesherOutput invalid = square();
        invalid.neighborList[1] = -1;
        List<String> differences = new ArrayList<>();

        TriangleMeshers.comparing(input -> original, input -> invalid, differences::addAll).mesh(squareInput());

        assertThat(differences).anyMatch(message -> message.startsWith("reference contract:"));
    }

    @Test
    void reportsInvalidPrimaryAndKeepsItInLoggingMode() {
        TriangleMesherOutput invalid = square();
        invalid.neighborList[1] = -1;
        TriangleMesherOutput reference = square();
        List<String> differences = new ArrayList<>();

        TriangleMesherOutput result =
                TriangleMeshers.comparing(input -> invalid, input -> reference, differences::addAll)
                        .mesh(squareInput());

        assertThat(result).as("logging mode primary output").isSameAs(invalid);
        assertThat(differences)
                .as("primary contract violations")
                .anyMatch(message -> message.startsWith("primary contract:"));
    }

    @Test
    void treatsSignedZeroAsEquivalentWithoutCallingTheHandler() {
        TriangleMesherOutput original = square();
        TriangleMesherOutput signedZero = square();
        signedZero.pointList[0] = -0.0;
        signedZero.pointList[1] = -0.0;
        List<String> differences = new ArrayList<>();

        TriangleMesherOutput result =
                TriangleMeshers.comparing(
                                input -> original,
                                input -> signedZero,
                                messages -> {
                                    differences.add("handler called");
                                    differences.addAll(messages);
                                })
                        .mesh(squareInput());

        assertThat(result).as("equal primary output").isSameAs(original);
        assertThat(differences).as("handler is called only for differences").isEmpty();
    }

    @Test
    void detectsCoordinateRegionAndMarkerDifferences() {
        TriangleMesherOutput original = square();
        TriangleMesherOutput changed = square();
        changed.pointList[2] = 1.01;
        changed.triangleAttributeList[0] = 43;
        changed.segmentMarkerList[0] = 2;

        assertThat(MeshComparison.compare(original, changed))
                .anyMatch(message -> message.startsWith("points:"))
                .anyMatch(message -> message.startsWith("triangles/regions:"))
                .anyMatch(message -> message.startsWith("segments/markers:"));
    }

    private static TriangleMesherInput squareInput() {
        TriangleMesherInput.Builder builder = TriangleMesherInput.builder();
        builder.point(0, 0);
        builder.point(1, 0);
        builder.point(1, 1);
        builder.point(0, 1);
        return builder.segment(0, 1, 1)
                .segment(1, 2, 1)
                .segment(2, 3, 1)
                .segment(3, 0, 1)
                .region(0.25, 0.25, 42, -1)
                .build();
    }

    private static TriangleMesherOutput square() {
        TriangleMesherOutput output = new TriangleMesherOutput();
        output.numberOfPoints = 4;
        output.numberOfTriangles = 2;
        output.numberOfSegments = 4;
        output.pointList = new double[] {0, 0, 1, 0, 1, 1, 0, 1};
        output.triangleList = new int[] {0, 1, 2, 0, 2, 3};
        output.triangleAttributeList = new double[] {42, 42};
        output.neighborList = new int[] {-1, 1, -1, -1, -1, 0};
        output.segmentList = new int[] {0, 1, 1, 2, 2, 3, 3, 0};
        output.segmentMarkerList = new int[] {1, 1, 1, 1};
        return output;
    }
}
