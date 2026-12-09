package com.example.placeholder.triangle.impl.java25;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.InputValidator;
import com.example.placeholder.triangle.impl.FailureCapture;
import com.example.placeholder.triangle.impl.NativeTriangle;

import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Pure-Java {@link TriangleMesher} on Java 25: {@link Triangle}, the Java 25 port of Triangle, given the switches the
 * native bindings pass, so it produces the native mesh exactly.
 */
public final class Java25TriangleMesher implements TriangleMesher {

    @Override
    public TriangleMesherOutput mesh(TriangleMesherInput input) {
        /* Fail fast on a malformed DTO, with the validator's detailed messages rather than Triangle's single status
        code. */
        try {
            InputValidator.requireValid(input);
        } catch (RuntimeException e) {
            throw FailureCapture.annotate(input, e); /* dump the repro, then rethrow */
        }
        var switches = NativeTriangle.switches(input);
        try {
            return fromPort(Triangle.triangulate(switches, toPort(input)));
        } catch (TriangleException e) {
            var failure = new IllegalStateException(
                    "Triangle failed: %s (status %d, switches %s)".formatted(e.getMessage(), e.code(), switches), e);
            throw FailureCapture.annotate(input, failure);
        } catch (RuntimeException e) {
            throw FailureCapture.annotate(input, e);
        }
    }

    private static Triangle.Input toPort(TriangleMesherInput input) {
        var in = Triangle.Input.of(Arrays.copyOf(input.pointList, 2 * input.numberOfPoints));
        if (input.numberOfSegments > 0 && input.segmentList != null) {
            var markers = input.segmentMarkerList;
            in = in.withSegments(
                    Arrays.copyOf(input.segmentList, 2 * input.numberOfSegments),
                    markers == null ? null : Arrays.copyOf(markers, input.numberOfSegments));
        }
        if (input.numberOfHoles > 0 && input.holeList != null) {
            in = in.withHoles(Arrays.copyOf(input.holeList, 2 * input.numberOfHoles));
        }
        if (input.numberOfRegions > 0 && input.regionList != null) {
            in = in.withRegions(Arrays.copyOf(input.regionList, 4 * input.numberOfRegions));
        }
        return in;
    }

    private static TriangleMesherOutput fromPort(Triangle.Output out) {
        var r = new TriangleMesherOutput();
        r.numberOfPoints = out.numPoints();
        r.numberOfTriangles = out.numTriangles();
        r.numberOfSegments = out.numSegments();
        r.pointList = out.points() instanceof double[] points ? points : new double[0];
        r.triangleList = out.triangles() instanceof int[] triangles ? triangles : new int[0];
        if (out.numTriangleAttributes() > 0 && out.triangleAttributes() instanceof double[] attributes) {
            /* The regional attribute is the first one. */
            var na = out.numTriangleAttributes();
            r.triangleAttributeList =
                    IntStream.range(0, out.numTriangles()).mapToDouble(i -> attributes[i * na]).toArray();
        }
        r.neighborList = out.neighbors() instanceof int[] neighbors ? neighbors : new int[0];
        r.segmentList = out.segments();
        r.segmentMarkerList = out.segmentMarkers();
        return r;
    }
}
