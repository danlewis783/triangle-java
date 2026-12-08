package com.example.placeholder.triangle.impl;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.InputValidator;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link TriangleMesher} backed by the native Triangle library via JNA.
 * <p>
 * Marshals the input arrays into native memory, calls {@code triangulate()} with switches derived from the input,
 * copies the output mesh back into a {@link TriangleMesherOutput}, and frees the arrays Triangle allocated.
 * <p>
 * The input is checked with {@link InputValidator} first. If Triangle still reports an error, it has freed its own
 * allocations, and this throws an {@link IllegalStateException} carrying Triangle's description, annotated with the
 * captured input by {@link FailureCapture}.
 * <p>
 * Several threads may mesh at once: the light build of Triangle keeps no global state (its random seed lives in each
 * call's mesh), and each call here uses its own native memory.
 */
public final class NativeTriangleMesher implements TriangleMesher {

    @Override
    public TriangleMesherOutput mesh(TriangleMesherInput input) {
        /* Fail fast on a malformed DTO, with the validator's detailed messages
        rather than Triangle's single status code. */
        try {
            InputValidator.requireValid(input);
        } catch (RuntimeException e) {
            throw FailureCapture.annotate(input, e); /* dump the repro, then rethrow */
        }
        TriangulateIO in = new TriangulateIO();
        TriangulateIO out = new TriangulateIO();
        List<Memory> owned = new ArrayList<>();
        try {
            in.pointlist = doubles(input.pointList, input.numberOfPoints * 2, owned);
            in.numberofpoints = input.numberOfPoints;
            if (input.numberOfSegments > 0 && input.segmentList != null) {
                in.segmentlist = ints(input.segmentList, input.numberOfSegments * 2, owned);
                in.numberofsegments = input.numberOfSegments;
                if (input.segmentMarkerList != null) {
                    in.segmentmarkerlist = ints(input.segmentMarkerList, input.numberOfSegments, owned);
                }
            }
            if (input.numberOfHoles > 0 && input.holeList != null) {
                in.holelist = doubles(input.holeList, input.numberOfHoles * 2, owned);
                in.numberofholes = input.numberOfHoles;
            }
            if (input.numberOfRegions > 0 && input.regionList != null) {
                in.regionlist = doubles(input.regionList, input.numberOfRegions * 4, owned);
                in.numberofregions = input.numberOfRegions;
            }

            String switches = buildSwitches(input);
            int status = TriangleLibrary.INSTANCE.triangulate(switches, in, out, null);
            if (status != TriangleLibrary.TRIANGLE_OK) {
                /* Triangle has freed what it allocated and left out untouched. */
                throw FailureCapture.annotate(
                        input,
                        new IllegalStateException(
                                "native Triangle failed: "
                                        + TriangleLibrary.INSTANCE.tristrerror(status)
                                        + " (status "
                                        + status
                                        + ", switches "
                                        + switches
                                        + ")"));
            }

            TriangleMesherOutput result = readOutput(out);
            freeTriangleArrays(out);
            return result;
        } finally {
            for (Memory m : owned) {
                m.close();
            }
        }
    }

    private static String buildSwitches(TriangleMesherInput input) {
        StringBuilder sw = new StringBuilder("p"); /* PSLG */
        if (input.minAngleDegrees > 0) {
            sw.append('q').append(input.minAngleDegrees); /* quality */
        }
        if (input.numberOfRegions > 0) {
            sw.append("Aa"); /* regional attributes + per-region max area */
        }
        sw.append('n'); /* neighbour list */
        sw.append('z'); /* zero-based indexing */
        if (input.quiet) {
            sw.append('Q');
        }
        return sw.toString();
    }

    private static TriangleMesherOutput readOutput(TriangulateIO out) {
        TriangleMesherOutput r = new TriangleMesherOutput();
        r.numberOfPoints = out.numberofpoints;
        r.numberOfTriangles = out.numberoftriangles;
        r.numberOfSegments = out.numberofsegments;

        r.pointList = out.pointlist != null ? out.pointlist.getDoubleArray(0, out.numberofpoints * 2) : new double[0];
        int corners = out.numberofcorners > 0 ? out.numberofcorners : 3;
        r.triangleList =
                out.trianglelist != null
                        ? out.trianglelist.getIntArray(0, out.numberoftriangles * corners)
                        : new int[0];

        if (out.numberoftriangleattributes > 0 && out.triangleattributelist != null) {
            int na = out.numberoftriangleattributes;
            double[] all = out.triangleattributelist.getDoubleArray(0, out.numberoftriangles * na);
            double[] first = new double[out.numberoftriangles];
            for (int i = 0; i < out.numberoftriangles; i++) {
                first[i] = all[i * na];
            }
            r.triangleAttributeList = first;
        }
        if (out.neighborlist != null) {
            r.neighborList = out.neighborlist.getIntArray(0, out.numberoftriangles * 3);
        }
        if (out.segmentlist != null) {
            r.segmentList = out.segmentlist.getIntArray(0, out.numberofsegments * 2);
        }
        if (out.segmentmarkerlist != null) {
            r.segmentMarkerList = out.segmentmarkerlist.getIntArray(0, out.numberofsegments);
        }
        return r;
    }

    /** Free only the arrays Triangle allocated; holelist/regionlist alias input. */
    private static void freeTriangleArrays(TriangulateIO out) {
        @Nullable
        Pointer[] allocated = {
            out.pointlist,
            out.pointattributelist,
            out.pointmarkerlist,
            out.trianglelist,
            out.triangleattributelist,
            out.neighborlist,
            out.segmentlist,
            out.segmentmarkerlist,
            out.edgelist,
            out.edgemarkerlist
        };
        for (Pointer p : allocated) {
            if (p != null) {
                TriangleLibrary.INSTANCE.trifree(p);
            }
        }
    }

    private static Memory doubles(double[] data, int count, List<Memory> owned) {
        Memory m = new Memory((long) count * Double.BYTES);
        m.write(0, data, 0, count);
        owned.add(m);
        return m;
    }

    private static Memory ints(int[] data, int count, List<Memory> owned) {
        Memory m = new Memory((long) count * Integer.BYTES);
        m.write(0, data, 0, count);
        owned.add(m);
        return m;
    }
}
