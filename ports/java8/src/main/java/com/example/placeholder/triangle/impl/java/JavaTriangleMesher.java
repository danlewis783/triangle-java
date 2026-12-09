package com.example.placeholder.triangle.impl.java;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.InputValidator;
import com.example.placeholder.triangle.impl.FailureCapture;
import com.example.placeholder.triangle.impl.NativeTriangle;

import java.util.Arrays;

/**
 * Pure-Java {@link TriangleMesher}: {@link Triangle}, the Java port of Triangle, given the switches the native bindings
 * pass, so it produces the native mesh exactly.
 */
public final class JavaTriangleMesher implements TriangleMesher {

    @Override
    public TriangleMesherOutput mesh(TriangleMesherInput input) {
        /* Fail fast on a malformed DTO, with the validator's detailed messages rather than Triangle's single status
        code. */
        try {
            InputValidator.requireValid(input);
        } catch (RuntimeException e) {
            throw FailureCapture.annotate(input, e); /* dump the repro, then rethrow */
        }
        String switches = NativeTriangle.switches(input);
        Triangle.Output out;
        try {
            out = Triangle.triangulate(switches, toPort(input));
        } catch (TriangleException e) {
            IllegalStateException failure = new IllegalStateException(
                    "Triangle failed: " + e.getMessage() + " (status " + e.code() + ", switches " + switches + ")", e);
            throw FailureCapture.annotate(input, failure);
        } catch (RuntimeException e) {
            throw FailureCapture.annotate(input, e);
        }
        return fromPort(out);
    }

    private static Triangle.Input toPort(TriangleMesherInput input) {
        Triangle.Input in = new Triangle.Input();
        in.points = Arrays.copyOf(input.pointList, 2 * input.numberOfPoints);
        if (input.numberOfSegments > 0 && input.segmentList != null) {
            in.segments = Arrays.copyOf(input.segmentList, 2 * input.numberOfSegments);
            if (input.segmentMarkerList != null) {
                in.segmentMarkers = Arrays.copyOf(input.segmentMarkerList, input.numberOfSegments);
            }
        }
        if (input.numberOfHoles > 0 && input.holeList != null) {
            in.holes = Arrays.copyOf(input.holeList, 2 * input.numberOfHoles);
        }
        if (input.numberOfRegions > 0 && input.regionList != null) {
            in.regions = Arrays.copyOf(input.regionList, 4 * input.numberOfRegions);
        }
        return in;
    }

    private static TriangleMesherOutput fromPort(Triangle.Output out) {
        TriangleMesherOutput r = new TriangleMesherOutput();
        r.numberOfPoints = out.numPoints;
        r.numberOfTriangles = out.numTriangles;
        r.numberOfSegments = out.numSegments;
        r.pointList = out.points != null ? out.points : new double[0];
        r.triangleList = out.triangles != null ? out.triangles : new int[0];
        double[] attributes = out.triangleAttributes;
        if (out.numTriangleAttributes > 0 && attributes != null) {
            /* The regional attribute is the first one. */
            int na = out.numTriangleAttributes;
            double[] first = new double[out.numTriangles];
            for (int i = 0; i < out.numTriangles; i++) {
                first[i] = attributes[i * na];
            }
            r.triangleAttributeList = first;
        }
        r.neighborList = out.neighbors != null ? out.neighbors : new int[0];
        r.segmentList = out.segments;
        r.segmentMarkerList = out.segmentMarkers;
        return r;
    }
}
