package com.example.placeholder.triangle.contract;

import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.TriangleMeshers;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

final class MeshValidatorRenumberingTest {

    @Test
    void preservesQualityExemptionsAndSegmentCoverageAfterRenumbering() {
        TriangleMesherInput input = acuteTriangle();
        TriangleMesherOutput original = TriangleMeshers.javaMesher().mesh(input);
        assertThat(original).as("refined acute triangle").isNotNull();
        assertThat(original.numberOfPoints).as("refinement inserted shell points").isGreaterThan(3);
        assertThat(MeshValidator.validate(original, input)).as("original mesh").isEmpty();

        TriangleMesherInput withoutExemptions = new TriangleMesherInput();
        withoutExemptions.minAngleDegrees = input.minAngleDegrees;
        assertThat(MeshValidator.validate(original, withoutExemptions))
                .as("the mesh contains below-bound angles that require the input-join exemption")
                .anyMatch(message -> message.startsWith("quality:"));

        TriangleMesherOutput renumbered = reversePointOrder(original);
        assertThat(MeshValidator.validate(renumbered, input))
                .as("renumbered mesh keeps input geometry and quality exemptions")
                .isEmpty();
        assertThat(MeshComparison.compare(original, renumbered)).as("same mesh").isEmpty();
    }

    @Test
    void stillRejectsGapsInRenumberedOutputSegments() {
        TriangleMesherInput input = acuteTriangle();
        TriangleMesherOutput original = TriangleMeshers.javaMesher().mesh(input);
        assertThat(original).as("refined acute triangle").isNotNull();
        TriangleMesherOutput renumbered = reversePointOrder(original);
        assertThat(renumbered.segmentList).as("output segments").isNotNull();
        renumbered.segmentList = Arrays.copyOf(renumbered.segmentList,
                2 * (renumbered.numberOfSegments - 1));
        renumbered.numberOfSegments--;

        assertThat(MeshValidator.validate(renumbered, input))
                .as("missing boundary subsegment after renumbering")
                .anyMatch(message -> message.startsWith("segment-coverage:"));
    }

    private static TriangleMesherInput acuteTriangle() {
        TriangleMesherInput.Builder builder = TriangleMesherInput.builder();
        builder.point(0, 0);
        builder.point(4, 0);
        builder.point(4, 0.5);
        return builder.segment(0, 1, 1).segment(1, 2, 1).segment(2, 0, 1)
                .minAngleDegrees(20).build();
    }

    private static TriangleMesherOutput reversePointOrder(TriangleMesherOutput original) {
        TriangleMesherOutput result = new TriangleMesherOutput();
        result.numberOfPoints = original.numberOfPoints;
        result.numberOfTriangles = original.numberOfTriangles;
        result.numberOfSegments = original.numberOfSegments;
        result.pointList = new double[original.pointList.length];
        for (int i = 0; i < original.numberOfPoints; i++) {
            int target = original.numberOfPoints - 1 - i;
            result.pointList[2 * target] = original.pointList[2 * i];
            result.pointList[2 * target + 1] = original.pointList[2 * i + 1];
        }
        result.triangleList = Arrays.stream(original.triangleList)
                .map(index -> original.numberOfPoints - 1 - index).toArray();
        assertThat(original.segmentList).as("original output segments").isNotNull();
        result.segmentList = Arrays.stream(original.segmentList)
                .map(index -> original.numberOfPoints - 1 - index).toArray();
        result.neighborList = original.neighborList.clone();
        result.triangleAttributeList = original.triangleAttributeList == null
                ? null : original.triangleAttributeList.clone();
        result.segmentMarkerList = original.segmentMarkerList == null
                ? null : original.segmentMarkerList.clone();
        return result;
    }
}
