package com.example.placeholder.triangle.impl.jna;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;

import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * JNA binding to a native Triangle shared library ({@code triangle.dll} / {@code .so}) with triangle.h's C interface,
 * whose {@code triangulate()} returns a status instead of ending the process: the {@code light} or {@code
 * original-fixes} branch of the triangle repository, or the Rust port.
 * <p>
 * {@link #bundled()} is the build of the light branch this jar bundles under JNA's classpath resource prefix (e.g.
 * {@code /win32-x86-64/triangle.dll}); {@link #load(Path)} loads another build from a file.
 */
interface TriangleLibrary extends Library {

    /**
     * The status {@link #triangulate} returns on success; every other status is an error code from triangle.h: one of
     * the {@code TRIANGLE_E} codes, or {@code TRIANGLE_ERROR} for the original-fixes branch.
     */
    int TRIANGLE_OK = 0;

    /**
     * The library bundled in this jar, loaded when first asked for.
     *
     * @return the bundled library
     * @throws UnsatisfiedLinkError if the platform has no bundled build
     */
    static TriangleLibrary bundled() {
        return Bundled.LIBRARY;
    }

    /**
     * Load a build of Triangle from a file.
     *
     * @param file the library, for example {@code triangle-rust.dll}
     * @return the library
     * @throws UnsatisfiedLinkError if the library cannot be loaded
     */
    static TriangleLibrary load(Path file) {
        return Native.load(file.toAbsolutePath().toString(), TriangleLibrary.class);
    }

    /**
     * {@code int triangulate(char *switches, struct triangulateio *in, struct triangulateio *out, struct triangulateio
     * *vorout)}. Triangle only reads {@code switches}. {@code vorout} is never used; pass {@code null}. Returns {@link
     * #TRIANGLE_OK} or an error code. On failure the light branch and the Rust port leave {@code out} as it was and
     * free everything they allocated; the original-fixes branch leaks it.
     */
    int triangulate(String switches, TriangulateIO in, TriangulateIO out, @Nullable TriangulateIO vorout);

    /** {@code void trifree(void *)} - frees an array Triangle allocated. */
    void trifree(Pointer memptr);

    /** {@code const char *tristrerror(int status)} - describes a status that {@link #triangulate} returned. */
    String tristrerror(int status);

    /**
     * Holds the bundled library, so that it is loaded only when asked for. JNA reads the static fields of the
     * interface it loads a library for, so a field there would load the bundled library along with any other.
     */
    final class Bundled {

        static final TriangleLibrary LIBRARY = Native.load("triangle", TriangleLibrary.class);

        private Bundled() {}
    }
}
