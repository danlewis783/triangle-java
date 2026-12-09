package com.example.placeholder.triangle.impl.ffm;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.NoSuchElementException;

/**
 * A build of native Triangle loaded from a file, with triangle.h's C interface: {@code triangulate} returns a status
 * instead of ending the process, and {@code trifree} and {@code tristrerror} are exported. C original's
 * {@code original-fixes} branch, C light, and the Rust port are such builds.
 * <p>
 * The library stays loaded as long as this object can be reached. Its functions may be called from several threads at
 * once.
 */
@SuppressWarnings("restricted") // Loading a library and linking to its functions is what this class is for.
final class TriangleLibrary {

    /**
     * The status {@link #triangulate} returns on success; every other status is an error code from triangle.h: one of
     * the {@code TRIANGLE_E} codes, or {@code TRIANGLE_ERROR} for C original.
     */
    static final int TRIANGLE_OK = 0;

    private static final Linker LINKER = Linker.nativeLinker();

    /** {@code int triangulate(char *, struct triangulateio *, struct triangulateio *, struct triangulateio *)}. */
    private final MethodHandle triangulate;

    /** {@code void trifree(void *)}. */
    private final MethodHandle trifree;

    /** {@code const char *tristrerror(int)}. */
    private final MethodHandle tristrerror;

    private TriangleLibrary(Path file, SymbolLookup lookup) {
        triangulate = function(file, lookup, "triangulate", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS,
                ADDRESS));
        trifree = function(file, lookup, "trifree", FunctionDescriptor.ofVoid(ADDRESS));
        tristrerror = function(file, lookup, "tristrerror", FunctionDescriptor.of(ADDRESS, JAVA_INT));
    }

    /**
     * Loads a build of Triangle from a file.
     *
     * @param file the library, for example {@code triangle-rust.dll}
     * @return the library
     * @throws UnsatisfiedLinkError if the library cannot be loaded, or does not export one of the functions
     */
    static TriangleLibrary load(Path file) {
        SymbolLookup lookup;
        try {
            /* With an automatic arena, the library is unloaded once neither this object nor a call in progress
            refers to it. */
            lookup = SymbolLookup.libraryLookup(file.toAbsolutePath(), Arena.ofAuto());
        } catch (IllegalArgumentException e) {
            throw unsatisfied("cannot load " + file, e);
        }
        return new TriangleLibrary(file, lookup);
    }

    private static MethodHandle function(Path file, SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
        MemorySegment address;
        try {
            address = lookup.findOrThrow(name);
        } catch (NoSuchElementException e) {
            throw unsatisfied(file + " does not export " + name, e);
        }
        return LINKER.downcallHandle(address, descriptor);
    }

    private static UnsatisfiedLinkError unsatisfied(String message, Exception cause) {
        UnsatisfiedLinkError error = new UnsatisfiedLinkError(message + ": " + cause.getMessage());
        error.initCause(cause);
        return error;
    }

    /**
     * Calls {@code triangulate}, with no Voronoi output. On failure C light and Rust leave {@code out} as it was and
     * free everything they allocated; C original leaks it.
     *
     * @param switches the switches, a null-terminated string
     * @param in the input, a {@code struct triangulateio}
     * @param out the output, a {@code struct triangulateio} whose arrays Triangle is to allocate
     * @return {@link #TRIANGLE_OK} or an error code
     */
    int triangulate(MemorySegment switches, MemorySegment in, MemorySegment out) {
        try {
            return (int) triangulate.invokeExact(switches, in, out, MemorySegment.NULL);
        } catch (Throwable t) {
            throw rethrown(t);
        }
    }

    /**
     * Calls {@code trifree}, which frees an array Triangle allocated.
     *
     * @param array the array
     */
    void trifree(MemorySegment array) {
        try {
            trifree.invokeExact(array);
        } catch (Throwable t) {
            throw rethrown(t);
        }
    }

    /**
     * Calls {@code tristrerror}, which describes a status {@link #triangulate} returned.
     *
     * @param status the status
     * @return the description
     */
    String tristrerror(int status) {
        MemorySegment description;
        try {
            description = (MemorySegment) tristrerror.invokeExact(status);
        } catch (Throwable t) {
            throw rethrown(t);
        }
        if (description.address() == 0) {
            return "unknown status";
        }
        /* The string's length is unknown until its terminating zero is found. */
        return description.reinterpret(Long.MAX_VALUE).getString(0);
    }

    /** A downcall throws no checked exception, so what it throws is thrown again as it is. */
    private static RuntimeException rethrown(Throwable t) {
        if (t instanceof Error e) {
            throw e;
        }
        return t instanceof RuntimeException e ? e : new IllegalStateException(t);
    }
}
