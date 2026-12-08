package com.example.placeholder.triangle.impl;

import com.example.placeholder.triangle.TriangleMesherInput;

/**
 * What the bindings to native Triangle (JNA, JNI, and SWIG) share, so each asks the C library for the same mesh and
 * reports its failures the same way.
 */
public final class NativeTriangle {

    private NativeTriangle() {}

    /**
     * The {@code triangulate()} switches for {@code input}: a PSLG ({@code p}), the quality bound when there is one
     * ({@code q}), regional attributes and per-region maximum areas when there are regions ({@code Aa}), the neighbour
     * list ({@code n}), zero-based indexing ({@code z}), and quiet output when asked ({@code Q}).
     *
     * @param input the mesher input
     * @return the switches, for example {@code pq20.0Aanz}
     */
    public static String switches(TriangleMesherInput input) {
        StringBuilder sw = new StringBuilder("p");
        if (input.minAngleDegrees > 0) {
            sw.append('q').append(input.minAngleDegrees);
        }
        if (input.numberOfRegions > 0) {
            sw.append("Aa");
        }
        sw.append('n');
        sw.append('z');
        if (input.quiet) {
            sw.append('Q');
        }
        return sw.toString();
    }

    /**
     * The exception for a {@code triangulate()} call that failed.
     *
     * @param status the status {@code triangulate()} returned instead of {@code TRIANGLE_OK}
     * @param description Triangle's description of {@code status}, from {@code tristrerror()}
     * @param switches the switches of the call
     * @return the exception to throw
     */
    public static IllegalStateException failure(int status, String description, String switches) {
        return new IllegalStateException(
                "native Triangle failed: " + description + " (status " + status + ", switches " + switches + ")");
    }
}
