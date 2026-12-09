package com.example.placeholder.triangle.impl.jni;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.InputValidator;
import com.example.placeholder.triangle.impl.FailureCapture;
import com.example.placeholder.triangle.impl.NativeTriangle;

/**
 * {@link TriangleMesher} backed by the native Triangle library via hand-written JNI glue ({@link TriangleJni}).
 * <p>
 * The glue passes the input arrays to {@code triangulate()} with switches derived from the input, copies the output
 * mesh straight into a {@link TriangleMesherOutput}, and frees the arrays Triangle allocated. The output is the same,
 * field for field, as the JNA binding's: the points, triangles, and neighbours; each triangle's first attribute (its
 * region attribute) when there is one; and the output segments with their markers.
 * <p>
 * The input is checked with {@link InputValidator} first. If Triangle still reports an error, this throws an {@link
 * IllegalStateException} carrying Triangle's description, annotated with the captured input by {@link FailureCapture}.
 * <p>
 * Several threads may mesh at once with glue linked to C light or Rust, which keep no global state; the glue keeps none
 * either. C original keeps global state, so with its glue only one thread at a time may mesh.
 * <p>
 * The glue is chosen for the whole JVM: the bundled {@code trianglejni.dll}, linked to C light, or the glue DLL the
 * system property {@code triangle.jni.library} names.
 */
public final class JniTriangleMesher implements TriangleMesher {

    @Override
    public TriangleMesherOutput mesh(TriangleMesherInput input) {
        /* Fail fast on a malformed DTO, with the validator's detailed messages
        rather than Triangle's single status code. */
        try {
            InputValidator.requireValid(input);
        } catch (RuntimeException e) {
            throw FailureCapture.annotate(input, e); /* dump the repro, then rethrow */
        }
        boolean segments = input.numberOfSegments > 0 && input.segmentList != null;
        boolean holes = input.numberOfHoles > 0 && input.holeList != null;
        boolean regions = input.numberOfRegions > 0 && input.regionList != null;

        String switches = NativeTriangle.switches(input);
        TriangleMesherOutput output = new TriangleMesherOutput();
        int status =
                TriangleJni.triangulate(
                        switches,
                        input.pointList,
                        input.numberOfPoints,
                        segments ? input.segmentList : null,
                        segments ? input.segmentMarkerList : null,
                        segments ? input.numberOfSegments : 0,
                        holes ? input.holeList : null,
                        holes ? input.numberOfHoles : 0,
                        regions ? input.regionList : null,
                        regions ? input.numberOfRegions : 0,
                        output);
        if (status != TriangleJni.TRIANGLE_OK) {
            throw FailureCapture.annotate(
                    input, NativeTriangle.failure(status, TriangleJni.tristrerror(status), switches));
        }
        return output;
    }
}
