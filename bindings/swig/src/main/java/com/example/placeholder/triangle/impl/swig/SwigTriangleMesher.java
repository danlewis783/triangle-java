package com.example.placeholder.triangle.impl.swig;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.InputValidator;
import com.example.placeholder.triangle.impl.FailureCapture;
import com.example.placeholder.triangle.impl.NativeTriangle;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link TriangleMesher} backed by the native Triangle library via SWIG.
 * <p>
 * SWIG generates {@code TriangleSwig}, {@code TriangulateIo}, and the {@code SWIGTYPE_p_} pointer classes from {@code
 * src/main/swig/TriangleSwig.i} into this package, and the build links their C wrapper to a build of Triangle's static
 * library. This copies the input arrays into C arrays, calls {@code triangulate()} with switches derived from the
 * input, copies the output mesh back into a {@link TriangleMesherOutput}, and frees the arrays Triangle allocated. The
 * output is the same, field for field, as the JNA binding's.
 * <p>
 * The input is checked with {@link InputValidator} first. If Triangle still reports an error, this throws an {@link
 * IllegalStateException} carrying Triangle's description, annotated with the captured input by {@link FailureCapture}.
 * <p>
 * Several threads may mesh at once with a wrapper linked to C light or Rust, which keep no global state, since each call
 * here uses its own C arrays and structures. C original keeps global state, so with its wrapper only one thread at a
 * time may mesh.
 * <p>
 * The wrapper is chosen for the whole JVM: the bundled {@code triangleswig.dll}, linked to C light, or the wrapper DLL
 * the system property {@code triangle.swig.library} names, such as {@code triangleswig-rust.dll}.
 */
public final class SwigTriangleMesher implements TriangleMesher {

    @Override
    public TriangleMesherOutput mesh(TriangleMesherInput input) {
        /* Fail fast on a malformed DTO, with the validator's detailed messages
        rather than Triangle's single status code. */
        try {
            InputValidator.requireValid(input);
        } catch (RuntimeException e) {
            throw FailureCapture.annotate(input, e); /* dump the repro, then rethrow */
        }
        /* SWIG zeroes each new structure, and null output pointers tell
        Triangle to allocate the arrays itself. */
        TriangulateIo in = new TriangulateIo();
        TriangulateIo out = new TriangulateIo();
        List<SWIGTYPE_p_double> ownedDoubles = new ArrayList<>();
        List<SWIGTYPE_p_int> ownedInts = new ArrayList<>();
        try {
            in.setPointlist(doubles(input.pointList, input.numberOfPoints * 2, ownedDoubles));
            in.setNumberofpoints(input.numberOfPoints);
            if (input.numberOfSegments > 0 && input.segmentList != null) {
                in.setSegmentlist(ints(input.segmentList, input.numberOfSegments * 2, ownedInts));
                in.setNumberofsegments(input.numberOfSegments);
                if (input.segmentMarkerList != null) {
                    in.setSegmentmarkerlist(ints(input.segmentMarkerList, input.numberOfSegments, ownedInts));
                }
            }
            if (input.numberOfHoles > 0 && input.holeList != null) {
                in.setHolelist(doubles(input.holeList, input.numberOfHoles * 2, ownedDoubles));
                in.setNumberofholes(input.numberOfHoles);
            }
            if (input.numberOfRegions > 0 && input.regionList != null) {
                in.setRegionlist(doubles(input.regionList, input.numberOfRegions * 4, ownedDoubles));
                in.setNumberofregions(input.numberOfRegions);
            }

            String switches = NativeTriangle.switches(input);
            int status = TriangleSwig.triangulate(switches, in, out, null);
            if (status != TriangleSwig.TRIANGLE_OK) {
                /* Triangle has freed what it allocated and left out untouched, or, for C original, leaked it. */
                throw FailureCapture.annotate(
                        input, NativeTriangle.failure(status, TriangleSwig.tristrerror(status), switches));
            }
            try {
                return readOutput(out);
            } finally {
                freeTriangleArrays(out);
            }
        } finally {
            for (SWIGTYPE_p_double p : ownedDoubles) {
                TriangleSwig.free_doubles(p);
            }
            for (SWIGTYPE_p_int p : ownedInts) {
                TriangleSwig.free_ints(p);
            }
            in.delete();
            out.delete();
        }
    }

    /** Read the output as {@code JnaTriangleMesher} does, keeping only each triangle's first attribute. */
    private static TriangleMesherOutput readOutput(TriangulateIo out) {
        TriangleMesherOutput r = new TriangleMesherOutput();
        r.numberOfPoints = out.getNumberofpoints();
        r.numberOfTriangles = out.getNumberoftriangles();
        r.numberOfSegments = out.getNumberofsegments();

        SWIGTYPE_p_double points = out.getPointlist();
        r.pointList = points != null ? doublesOf(points, r.numberOfPoints * 2) : new double[0];
        int corners = out.getNumberofcorners() > 0 ? out.getNumberofcorners() : 3;
        SWIGTYPE_p_int triangles = out.getTrianglelist();
        r.triangleList = triangles != null ? intsOf(triangles, r.numberOfTriangles * corners) : new int[0];

        int na = out.getNumberoftriangleattributes();
        SWIGTYPE_p_double attributes = out.getTriangleattributelist();
        if (na > 0 && attributes != null) {
            double[] all = doublesOf(attributes, r.numberOfTriangles * na);
            double[] first = new double[r.numberOfTriangles];
            for (int i = 0; i < r.numberOfTriangles; i++) {
                first[i] = all[i * na];
            }
            r.triangleAttributeList = first;
        }
        SWIGTYPE_p_int neighbors = out.getNeighborlist();
        if (neighbors != null) {
            r.neighborList = intsOf(neighbors, r.numberOfTriangles * 3);
        }
        SWIGTYPE_p_int segments = out.getSegmentlist();
        if (segments != null) {
            r.segmentList = intsOf(segments, r.numberOfSegments * 2);
        }
        SWIGTYPE_p_int markers = out.getSegmentmarkerlist();
        if (markers != null) {
            r.segmentMarkerList = intsOf(markers, r.numberOfSegments);
        }
        return r;
    }

    /** Free only the arrays Triangle allocated; holelist/regionlist alias input. Freeing null does nothing. */
    private static void freeTriangleArrays(TriangulateIo out) {
        TriangleSwig.trifree_doubles(out.getPointlist());
        TriangleSwig.trifree_doubles(out.getPointattributelist());
        TriangleSwig.trifree_ints(out.getPointmarkerlist());
        TriangleSwig.trifree_ints(out.getTrianglelist());
        TriangleSwig.trifree_doubles(out.getTriangleattributelist());
        TriangleSwig.trifree_ints(out.getNeighborlist());
        TriangleSwig.trifree_ints(out.getSegmentlist());
        TriangleSwig.trifree_ints(out.getSegmentmarkerlist());
        TriangleSwig.trifree_ints(out.getEdgelist());
        TriangleSwig.trifree_ints(out.getEdgemarkerlist());
    }

    private static SWIGTYPE_p_double doubles(double[] data, int count, List<SWIGTYPE_p_double> owned) {
        SWIGTYPE_p_double p = requireAllocated(TriangleSwig.new_doubles(data, count));
        owned.add(p);
        return p;
    }

    private static SWIGTYPE_p_int ints(int[] data, int count, List<SWIGTYPE_p_int> owned) {
        SWIGTYPE_p_int p = requireAllocated(TriangleSwig.new_ints(data, count));
        owned.add(p);
        return p;
    }

    private static <T> T requireAllocated(@Nullable T pointer) {
        if (pointer == null) {
            throw new OutOfMemoryError("cannot allocate a C array for Triangle's input");
        }
        return pointer;
    }

    private static double[] doublesOf(SWIGTYPE_p_double values, int count) {
        double[] result = new double[count];
        if (count > 0) {
            TriangleSwig.get_doubles(values, count, result);
        }
        return result;
    }

    private static int[] intsOf(SWIGTYPE_p_int values, int count) {
        int[] result = new int[count];
        if (count > 0) {
            TriangleSwig.get_ints(values, count, result);
        }
        return result;
    }
}
