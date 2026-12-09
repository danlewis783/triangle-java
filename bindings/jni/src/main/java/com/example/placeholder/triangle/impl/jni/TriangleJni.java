package com.example.placeholder.triangle.impl.jni;

import com.example.placeholder.triangle.TriangleMesherOutput;
import com.example.placeholder.triangle.impl.NativeLibraryLoader;

import org.jetbrains.annotations.Nullable;

/**
 * JNI binding to native Triangle. The C side is {@code src/main/c/trianglejni.c}, built once for each build of Triangle
 * the bindings are tested against and linked to its static library. The jar bundles the glue linked to C light as
 * {@code trianglejni.dll}, which {@link NativeLibraryLoader} loads unless the system property
 * {@code triangle.jni.library} names another glue DLL, such as {@code trianglejni-rust.dll}.
 */
final class TriangleJni {

    static {
        NativeLibraryLoader.load("trianglejni", "triangle.jni.library");
    }

    /** The status {@link #triangulate} returns on success, {@code TRIANGLE_OK} in triangle.h. */
    static final int TRIANGLE_OK = 0;

    private TriangleJni() {}

    /**
     * Call {@code triangulate()} with {@code switches} on the given input arrays, which Triangle reads but does not
     * change. A null array, or a count of zero, leaves that input out.
     * <p>
     * On success this fills {@code output} the way {@link JniTriangleMesher} documents and returns {@link
     * #TRIANGLE_OK}. On failure it returns an error code of triangle.h and leaves {@code output} as it was; Triangle
     * has freed everything it allocated, or, for C original, leaked it. If the JVM runs out of memory while copying the
     * mesh out, the {@link OutOfMemoryError} is thrown instead.
     */
    static native int triangulate(
            String switches,
            double[] pointList,
            int numberOfPoints,
            int @Nullable [] segmentList,
            int @Nullable [] segmentMarkerList,
            int numberOfSegments,
            double @Nullable [] holeList,
            int numberOfHoles,
            double @Nullable [] regionList,
            int numberOfRegions,
            TriangleMesherOutput output);

    /** {@code tristrerror()}: describes a status that {@link #triangulate} returned. */
    static native String tristrerror(int status);
}
