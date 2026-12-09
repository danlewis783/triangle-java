package com.example.placeholder.triangle.impl.jna;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.InputValidator;
import com.example.placeholder.triangle.impl.FailureCapture;
import com.example.placeholder.triangle.impl.NativeTriangle;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;

import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link TriangleMesher} backed by the native Triangle library via JNA.
 * <p>
 * Marshals the input arrays into native memory, calls {@code triangulate()} with switches derived from the input,
 * copies the output mesh back into a {@link TriangleMesherOutput}, and frees the arrays Triangle allocated.
 * <p>
 * The input is checked with {@link InputValidator} first. If Triangle still reports an error, it has freed its own
 * allocations (C original leaks them), and this throws an {@link IllegalStateException} carrying Triangle's description, annotated with the
 * captured input by {@link FailureCapture}.
 * <p>
 * Several threads may mesh at once with C light and Rust, which keep no global state (the random seed lives in each
 * call's mesh), since each call here uses its own native memory. C original keeps global state, so with it only one
 * thread at a time may mesh.
 */
public final class JnaTriangleMesher implements TriangleMesher {

    private final TriangleLibrary library;

    /**
     * A mesher that calls the {@code triangle.dll} bundled in this jar, a build of the {@code light} branch of the
     * triangle repository.
     *
     * @throws UnsatisfiedLinkError if the platform has no bundled build
     */
    public JnaTriangleMesher() {
        this.library = TriangleLibrary.bundled();
    }

    /**
     * A mesher that calls the native library {@code library}: a build of Triangle that exports triangle.h's
     * {@code triangulate}, {@code trifree}, and {@code tristrerror}, and whose {@code triangulate} returns a status.
     * Meshers of different libraries may be used side by side in one JVM.
     *
     * @param library the library's file, for example {@code triangle-rust.dll}
     * @throws UnsatisfiedLinkError if the library cannot be loaded
     */
    public JnaTriangleMesher(Path library) {
        this.library = TriangleLibrary.load(library);
    }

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

            String switches = NativeTriangle.switches(input);
            int status = library.triangulate(switches, in, out, null);
            if (status != TriangleLibrary.TRIANGLE_OK) {
                /* Triangle has freed what it allocated and left out untouched, or, for C original, leaked it. */
                throw FailureCapture.annotate(
                        input, NativeTriangle.failure(status, library.tristrerror(status), switches));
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
    private void freeTriangleArrays(TriangulateIO out) {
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
                library.trifree(p);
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
