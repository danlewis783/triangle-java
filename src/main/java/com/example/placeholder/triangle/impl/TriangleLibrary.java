package com.example.placeholder.triangle.impl;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import org.jetbrains.annotations.Nullable;

/**
 * JNA binding to the native Triangle shared library ({@code triangle.dll} /
 * {@code .so}), loaded from the JNA classpath resource prefix
 * (e.g. {@code /win32-x86-64/triangle.dll}). It matches the {@code light}
 * branch of the triangle repository, whose {@code triangulate()} returns a
 * status instead of ending the process.
 */
interface TriangleLibrary extends Library {

    TriangleLibrary INSTANCE = Native.load("triangle", TriangleLibrary.class);

    /** The status {@link #triangulate} returns on success; every other status
        is one of the {@code TRIANGLE_E} codes in triangle.h. */
    int TRIANGLE_OK = 0;

    /**
     * {@code int triangulate(char *switches, struct triangulateio *in,
     * struct triangulateio *out, struct triangulateio *vorout)}.
     * Triangle only reads {@code switches}. {@code vorout} is never used; pass
     * {@code null}. Returns {@link #TRIANGLE_OK} or a {@code TRIANGLE_E} code;
     * on failure {@code out} is left as it was and Triangle has freed
     * everything it allocated.
     */
    int triangulate(String switches, TriangulateIO in, TriangulateIO out,
                    @Nullable TriangulateIO vorout);

    /** {@code void trifree(void *)} - frees an array Triangle allocated. */
    void trifree(Pointer memptr);

    /** {@code const char *tristrerror(int status)} - describes a status that
        {@link #triangulate} returned. */
    String tristrerror(int status);
}
