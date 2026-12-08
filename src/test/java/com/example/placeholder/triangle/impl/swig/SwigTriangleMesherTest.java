package com.example.placeholder.triangle.impl.swig;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Binding-level test of the SWIG-generated classes. The end-to-end tests it shares with the other bindings to the
 * native Triangle library are in {@code NativeBindingsTest}.
 */
class SwigTriangleMesherTest {

    @Test
    void bindingReportsAnErrorStatusInsteadOfEndingTheProcess() {
        /* InputValidator rejects duplicate points before they reach the native
        library, so call the binding directly: three points in one place. */
        SWIGTYPE_p_double points = TriangleSwig.new_doubles(new double[] {1, 1, 1, 1, 1, 1}, 6);
        TriangulateIo in = new TriangulateIo();
        TriangulateIo out = new TriangulateIo();
        try {
            in.setPointlist(points);
            in.setNumberofpoints(3);

            int status = TriangleSwig.triangulate("zQ", in, out, null);

            assertThat(status).as("TRIANGLE_EIDENTICAL from triangle.h").isEqualTo(TriangleSwig.TRIANGLE_EIDENTICAL);
            assertThat(TriangleSwig.tristrerror(status)).contains("same location");
            assertThat(out.getTrianglelist()).as("output left as it was").isNull();
        } finally {
            TriangleSwig.free_doubles(points);
            in.delete();
            out.delete();
        }
    }

    @Test
    void arraysCopyBetweenJavaAndCWhole() {
        double[] values = {0.5, -1, 1e300};
        SWIGTYPE_p_double c = TriangleSwig.new_doubles(values, values.length);
        try {
            double[] back = new double[values.length];
            TriangleSwig.get_doubles(c, values.length, back);
            assertThat(back).containsExactly(values);
        } finally {
            TriangleSwig.free_doubles(c);
        }
    }
}
