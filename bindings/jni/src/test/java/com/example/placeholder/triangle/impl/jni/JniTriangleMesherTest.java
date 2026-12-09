package com.example.placeholder.triangle.impl.jni;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.placeholder.triangle.TriangleMesherOutput;

import org.junit.jupiter.api.Test;

/**
 * Binding-level test of the JNI glue. The end-to-end tests it shares with the other bindings to the native Triangle
 * library are in {@code NativeBindingsTest}.
 */
class JniTriangleMesherTest {

    @Test
    void bindingReportsAnErrorStatusInsteadOfEndingTheProcess() {
        /* InputValidator rejects duplicate points before they reach the native
        library, so call the binding directly: three points in one place. */
        double[] points = {1, 1, 1, 1, 1, 1};
        TriangleMesherOutput out = new TriangleMesherOutput();

        int status = TriangleJni.triangulate("zQ", points, 3, null, null, 0, null, 0, null, 0, out);

        assertThat(status).as("TRIANGLE_EIDENTICAL from triangle.h").isEqualTo(8);
        assertThat(TriangleJni.tristrerror(status)).contains("same location");
        assertThat(out.triangleList).as("output left as it was").isNull();
        assertThat(points).as("input left as it was").containsExactly(1, 1, 1, 1, 1, 1);
    }
}
