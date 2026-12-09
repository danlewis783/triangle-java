package com.example.placeholder.triangle.impl.ffm;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;

import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;

/**
 * Binding-level tests of the FFM binding, with C light's DLL, which the build names in the system property
 * {@code triangle.ffm.library}. {@code BindingCellTest} in {@code matrix} tests it end to end with each library.
 */
class FfmTriangleMesherTest {

    private static final Path LIBRARY = Path.of(System.getProperty("triangle.ffm.library"));

    @Test
    void bindingReportsAnErrorStatusInsteadOfEndingTheProcess() {
        /* InputValidator rejects duplicate points before they reach the native
        library, so call the binding directly: three points in one place. */
        TriangleLibrary library = TriangleLibrary.load(LIBRARY);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment in = arena.allocate(TriangulateIo.LAYOUT);
            MemorySegment out = arena.allocate(TriangulateIo.LAYOUT);
            in.set(ADDRESS, TriangulateIo.POINTLIST, arena.allocateFrom(JAVA_DOUBLE, 1, 1, 1, 1, 1, 1));
            in.set(JAVA_INT, TriangulateIo.NUMBEROFPOINTS, 3);

            int status = library.triangulate(arena.allocateFrom("zQ"), in, out);

            assertThat(status).as("TRIANGLE_EIDENTICAL from triangle.h").isEqualTo(8);
            assertThat(library.tristrerror(status)).contains("same location");
            assertThat(out.get(ADDRESS, TriangulateIo.TRIANGLELIST).address()).as("output left as it was").isZero();
        }
    }

    @Test
    void meshesASquareWithAPointInside() {
        TriangleMesherInput in = new TriangleMesherInput();
        in.pointList = new double[] {0, 0, 1, 0, 1, 1, 0, 1, 0.5, 0.4};
        in.numberOfPoints = 5;
        in.segmentList = new int[] {0, 1, 1, 2, 2, 3, 3, 0};
        in.segmentMarkerList = new int[] {1, 2, 3, 4};
        in.numberOfSegments = 4;
        in.quiet = true;

        TriangleMesherOutput out = new FfmTriangleMesher(LIBRARY).mesh(in);

        assertThat(out.numberOfPoints).isEqualTo(5);
        assertThat(out.pointList).containsExactly(in.pointList);
        assertThat(out.numberOfTriangles).isEqualTo(4);
        assertThat(out.triangleList).hasSize(12).containsOnly(0, 1, 2, 3, 4);
        assertThat(out.neighborList).hasSize(12);
        assertThat(out.triangleAttributeList).isNull();
        assertThat(out.numberOfSegments).isEqualTo(4);
        assertThat(out.segmentList).hasSize(8);
        assertThat(out.segmentMarkerList).containsExactlyInAnyOrder(1, 2, 3, 4);
    }

    @Test
    void aMissingLibraryIsAnUnsatisfiedLinkError() {
        Path missing = LIBRARY.resolveSibling("no-such-triangle.dll");

        assertThatThrownBy(() -> new FfmTriangleMesher(missing))
                .isInstanceOf(UnsatisfiedLinkError.class)
                .hasMessageContaining("no-such-triangle.dll");
    }
}
