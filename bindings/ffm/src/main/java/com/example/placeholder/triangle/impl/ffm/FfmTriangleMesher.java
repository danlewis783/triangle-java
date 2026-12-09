package com.example.placeholder.triangle.impl.ffm;

import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.ALLOCATED;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.HOLELIST;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NEIGHBORLIST;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NUMBEROFCORNERS;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NUMBEROFHOLES;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NUMBEROFPOINTS;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NUMBEROFREGIONS;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NUMBEROFSEGMENTS;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NUMBEROFTRIANGLEATTRIBUTES;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.NUMBEROFTRIANGLES;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.POINTLIST;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.REGIONLIST;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.SEGMENTLIST;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.SEGMENTMARKERLIST;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.TRIANGLEATTRIBUTELIST;
import static com.example.placeholder.triangle.impl.ffm.TriangulateIo.TRIANGLELIST;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import com.example.placeholder.triangle.TriangleMesher;
import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.contract.InputValidator;
import com.example.placeholder.triangle.impl.FailureCapture;
import com.example.placeholder.triangle.impl.NativeTriangle;

import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.Objects;

/**
 * {@link TriangleMesher} backed by a build of native Triangle through the Foreign Function and Memory API of Java 25.
 * <p>
 * Copies the input arrays into native memory, calls {@code triangulate()} with the switches the other bindings use
 * ({@link NativeTriangle}), copies the output mesh into a {@link TriangleMesherOutput}, and frees the arrays Triangle
 * allocated.
 * <p>
 * The input is checked with {@link InputValidator} first. If Triangle still reports an error, it has freed its own
 * allocations (C original leaks them), and this throws an {@link IllegalStateException} carrying Triangle's
 * description, annotated with the captured input by {@link FailureCapture}.
 * <p>
 * Loading a library and calling it are restricted methods of the FFM API, so the JVM warns unless it is started with
 * {@code --enable-native-access=ALL-UNNAMED}, or with this jar's module named there.
 * <p>
 * Several threads may mesh at once with C light and Rust, which keep no global state, since each call here uses its
 * own native memory. C original keeps global state, so with it only one thread at a time may mesh.
 */
@SuppressWarnings("restricted") // Triangle's output arrays come back without a size, which reinterpret gives them.
public final class FfmTriangleMesher implements TriangleMesher {

    private final TriangleLibrary library;

    /**
     * A mesher that calls the native library {@code library}: a build of Triangle that exports triangle.h's
     * {@code triangulate}, {@code trifree}, and {@code tristrerror}, and whose {@code triangulate} returns a status.
     * Meshers of different libraries may be used side by side in one JVM.
     *
     * @param library the library's file, for example {@code triangle-rust.dll}
     * @throws UnsatisfiedLinkError if the library cannot be loaded
     */
    public FfmTriangleMesher(Path library) {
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
        try (Arena arena = Arena.ofConfined()) {
            /* Zeroed: every pointer Triangle is not given is NULL, so it allocates every output array. */
            MemorySegment in = arena.allocate(TriangulateIo.LAYOUT);
            MemorySegment out = arena.allocate(TriangulateIo.LAYOUT);
            in.set(ADDRESS, POINTLIST, doubles(arena, input.pointList, input.numberOfPoints * 2));
            in.set(JAVA_INT, NUMBEROFPOINTS, input.numberOfPoints);
            if (input.numberOfSegments > 0 && input.segmentList != null) {
                in.set(ADDRESS, SEGMENTLIST, ints(arena, input.segmentList, input.numberOfSegments * 2));
                in.set(JAVA_INT, NUMBEROFSEGMENTS, input.numberOfSegments);
                if (input.segmentMarkerList != null) {
                    in.set(ADDRESS, SEGMENTMARKERLIST, ints(arena, input.segmentMarkerList, input.numberOfSegments));
                }
            }
            if (input.numberOfHoles > 0 && input.holeList != null) {
                in.set(ADDRESS, HOLELIST, doubles(arena, input.holeList, input.numberOfHoles * 2));
                in.set(JAVA_INT, NUMBEROFHOLES, input.numberOfHoles);
            }
            if (input.numberOfRegions > 0 && input.regionList != null) {
                in.set(ADDRESS, REGIONLIST, doubles(arena, input.regionList, input.numberOfRegions * 4));
                in.set(JAVA_INT, NUMBEROFREGIONS, input.numberOfRegions);
            }

            String switches = NativeTriangle.switches(input);
            int status = library.triangulate(arena.allocateFrom(switches), in, out);
            if (status != TriangleLibrary.TRIANGLE_OK) {
                /* Triangle has freed what it allocated and left out untouched, or, for C original, leaked it. */
                throw FailureCapture.annotate(
                        input, NativeTriangle.failure(status, library.tristrerror(status), switches));
            }
            try {
                return readOutput(out);
            } finally {
                freeTriangleArrays(out);
            }
        }
    }

    private static TriangleMesherOutput readOutput(MemorySegment out) {
        TriangleMesherOutput r = new TriangleMesherOutput();
        int points = out.get(JAVA_INT, NUMBEROFPOINTS);
        int triangles = out.get(JAVA_INT, NUMBEROFTRIANGLES);
        int segments = out.get(JAVA_INT, NUMBEROFSEGMENTS);
        r.numberOfPoints = points;
        r.numberOfTriangles = triangles;
        r.numberOfSegments = segments;

        r.pointList = Objects.requireNonNullElseGet(doubles(out, POINTLIST, points * 2), () -> new double[0]);
        int corners = out.get(JAVA_INT, NUMBEROFCORNERS);
        r.triangleList = Objects.requireNonNullElseGet(
                ints(out, TRIANGLELIST, triangles * (corners > 0 ? corners : 3)), () -> new int[0]);

        int attributes = out.get(JAVA_INT, NUMBEROFTRIANGLEATTRIBUTES);
        if (attributes > 0) {
            double[] all = doubles(out, TRIANGLEATTRIBUTELIST, triangles * attributes);
            if (all != null) {
                double[] first = new double[triangles];
                for (int i = 0; i < triangles; i++) {
                    first[i] = all[i * attributes];
                }
                r.triangleAttributeList = first;
            }
        }
        int[] neighbors = ints(out, NEIGHBORLIST, triangles * 3);
        if (neighbors != null) {
            r.neighborList = neighbors;
        }
        r.segmentList = ints(out, SEGMENTLIST, segments * 2);
        r.segmentMarkerList = ints(out, SEGMENTMARKERLIST, segments);
        return r;
    }

    /** Frees only the arrays Triangle allocated; holelist and regionlist alias the input. */
    private void freeTriangleArrays(MemorySegment out) {
        for (long field : ALLOCATED) {
            MemorySegment array = out.get(ADDRESS, field);
            if (array.address() != 0) {
                library.trifree(array);
            }
        }
    }

    /** The first {@code count} elements of the {@code double} array at {@code field} of {@code struct}, or null. */
    private static double @Nullable [] doubles(MemorySegment struct, long field, int count) {
        MemorySegment array = struct.get(ADDRESS, field);
        return array.address() == 0 ? null : array.reinterpret((long) count * Double.BYTES).toArray(JAVA_DOUBLE);
    }

    /** The first {@code count} elements of the {@code int} array at {@code field} of {@code struct}, or null. */
    private static int @Nullable [] ints(MemorySegment struct, long field, int count) {
        MemorySegment array = struct.get(ADDRESS, field);
        return array.address() == 0 ? null : array.reinterpret((long) count * Integer.BYTES).toArray(JAVA_INT);
    }

    private static MemorySegment doubles(Arena arena, double[] data, int count) {
        MemorySegment m = arena.allocate(JAVA_DOUBLE, count);
        MemorySegment.copy(data, 0, m, JAVA_DOUBLE, 0, count);
        return m;
    }

    private static MemorySegment ints(Arena arena, int[] data, int count) {
        MemorySegment m = arena.allocate(JAVA_INT, count);
        MemorySegment.copy(data, 0, m, JAVA_INT, 0, count);
        return m;
    }
}
