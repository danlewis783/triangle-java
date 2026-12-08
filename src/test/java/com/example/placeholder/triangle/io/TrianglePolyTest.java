package com.example.placeholder.triangle.io;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.example.placeholder.triangle.TriangleMesherInput;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

class TrianglePolyTest {

    @TempDir Path dir;

    @Test
    void roundTripsEveryFieldExactly() {
        TriangleMesherInput in = TriangleMesherInput.builder().quiet(false).minAngleDegrees(28.5).build();
        in.pointList = new double[] {0, 0, 1, 0, 0.1 + 0.2, Math.PI, -0.0, 1e-300};
        in.numberOfPoints = 4;
        in.segmentList = new int[] {0, 1, 1, 2, 2, 3, 3, 0};
        in.segmentMarkerList = new int[] {1, 2, 3, -4};
        in.numberOfSegments = 4;
        in.holeList = new double[] {0.25, 0.75};
        in.numberOfHoles = 1;
        in.regionList = new double[] {0.5, 0.5, 7, 0.01, 0.6, 0.6, -1, 0};
        in.numberOfRegions = 2;

        TriangleMesherInput back = writeAndRead(in);

        assertThat(back).usingRecursiveComparison().isEqualTo(in);
    }

    @Test
    void segmentsWithoutMarkersReadBackWithoutMarkers() {
        TriangleMesherInput in = TriangleMesherInput.builder().build();
        in.pointList = new double[] {0, 0, 1, 0, 0, 1};
        in.numberOfPoints = 3;
        in.segmentList = new int[] {0, 1};
        in.numberOfSegments = 1;

        TriangleMesherInput back = writeAndRead(in);

        assertThat(back.segmentList).containsExactly(0, 1);
        assertThat(back.segmentMarkerList).isNull();
    }

    @Test
    void anInputWithOnlyPointsReadsBackWithNullLists() {
        TriangleMesherInput.Builder b = TriangleMesherInput.builder();
        b.point(0, 0);
        b.point(1, 0);
        b.point(0, 1);

        TriangleMesherInput back = writeAndRead(b.build());

        assertThat(back.numberOfPoints).isEqualTo(3);
        assertThat(back.segmentList).isNull();
        assertThat(back.holeList).isNull();
        assertThat(back.regionList).isNull();
        assertThat(back.minAngleDegrees).isZero();
        assertThat(back.quiet).isTrue();
    }

    @Test
    void readsAOneBasedFileWithVertexAttributesAndMarkersAndNoSwitches() throws IOException {
        Path poly = file(
                "# a hand-written file",
                "3 2 1 1",
                "1 0.0 0.0 9.5 1",
                "2 1.0 0.0 9.5 1",
                "3 0.0 1.0 9.5 0   # trailing comment",
                "",
                "3 0",
                "1 1 2",
                "2 2 3",
                "3 3 1",
                "0");

        TriangleMesherInput in = TrianglePoly.read(poly);

        assertThat(in.pointList).containsExactly(0, 0, 1, 0, 0, 1);
        assertThat(in.segmentList).containsExactly(0, 1, 1, 2, 2, 0);
        assertThat(in.numberOfRegions).as("the region section is optional").isZero();
        assertThat(in.minAngleDegrees).isZero();
        assertThat(in.quiet).isTrue();
    }

    @Test
    void aBareQMeansTwentyDegreesAsInTriangle() throws IOException {
        Path poly = file("# switches: pqnz", "1 2 0 0", "0 0 0", "0 0", "0");

        TriangleMesherInput in = TrianglePoly.read(poly);

        assertThat(in.minAngleDegrees).isEqualTo(20.0);
        assertThat(in.quiet).isFalse();
    }

    @Test
    void writesTheNativeSwitchesAsAReplayCommand() throws IOException {
        TriangleMesherInput.Builder b = TriangleMesherInput.builder().minAngleDegrees(33);
        int a = b.point(0, 0);
        int c = b.point(1, 0);
        int d = b.point(0, 1);
        Path poly = dir.resolve("case.poly");

        TrianglePoly.write(poly, b.segment(a, c).segment(c, d).segment(d, a).build());

        assertThat(Files.readAllLines(poly, StandardCharsets.UTF_8))
                .contains("#   triangle -pq33.0nzQ case.poly", "# switches: pq33.0nzQ");
    }

    @Test
    void rejectsMalformedFiles() throws IOException {
        Path threeD = file("1 3 0 0", "0 0 0 0", "0 0", "0");
        Path truncated = file("2 2 0 0", "0 0 0");
        Path trailing = file("1 2 0 0", "0 0 0", "0 0", "0", "0", "7");

        assertThatIllegalArgumentException().isThrownBy(() -> TrianglePoly.read(threeD)).withMessageContaining("not 2");
        assertThatIllegalArgumentException().isThrownBy(() -> TrianglePoly.read(truncated))
                .withMessageContaining("vertex number");
        assertThatIllegalArgumentException().isThrownBy(() -> TrianglePoly.read(trailing))
                .withMessageContaining("unexpected data");
    }

    @Test
    void refusesToWriteListsThatDisagreeWithTheirCounts() {
        TriangleMesherInput in = TriangleMesherInput.builder().build();
        in.pointList = new double[] {0, 0, 1, 0};
        in.numberOfPoints = 3;

        assertThatIllegalArgumentException().isThrownBy(() -> TrianglePoly.write(dir.resolve("bad.poly"), in))
                .withMessageContaining("pointList");
    }

    private TriangleMesherInput writeAndRead(TriangleMesherInput in) {
        Path poly = dir.resolve("roundtrip.poly");
        TrianglePoly.write(poly, in);
        return TrianglePoly.read(poly);
    }

    private Path file(String... lines) throws IOException {
        Path poly = Files.createTempFile(dir, "case", ".poly");
        Files.write(poly, String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
        return poly;
    }
}
