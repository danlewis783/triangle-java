package com.example.placeholder.triangle.impl.jna;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.jna.Memory;

import org.junit.jupiter.api.Test;

/**
 * Binding-level test of the JNA adapter. The end-to-end tests it shares with the other bindings to the native Triangle
 * library are in {@code NativeBindingsTest}.
 */
class JnaTriangleMesherTest {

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

            int status = TriangleLibrary.bundled().triangulate("zQ", in, out, null);

            assertThat(status).as("TRIANGLE_EIDENTICAL from triangle.h").isEqualTo(8);
            assertThat(TriangleLibrary.bundled().tristrerror(status)).contains("same location");
            assertThat(out.trianglelist).as("output left as it was").isNull();
        }
    }
}
