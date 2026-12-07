package com.example.placeholder.triangle;

import com.example.placeholder.triangle.impl.CapturingTriangleMesher;
import com.example.placeholder.triangle.impl.ComparingTriangleMesher;
import com.example.placeholder.triangle.impl.DifferentialTriangleMesher;
import com.example.placeholder.triangle.impl.JavaTriangleMesher;
import com.example.placeholder.triangle.impl.NativeTriangleMesher;
import com.example.placeholder.triangle.impl.ValidatingTriangleMesher;

import java.util.List;
import java.util.function.Consumer;

/**
 * Factory for {@link TriangleMesher} implementations and decorators. The
 * consumer depends only on this and {@link TriangleMesher}; the concrete
 * implementations stay in {@code com.example.placeholder.triangle.impl}.
 */
public final class TriangleMeshers {

    private TriangleMeshers() {
    }

    /** The native (JNA) Triangle implementation. */
    public static TriangleMesher nativeMesher() {
        return new NativeTriangleMesher();
    }

    /** The pure-Java implementation (constrained Delaunay + Ruppert refinement). */
    public static TriangleMesher javaMesher() {
        return new JavaTriangleMesher();
    }

    /** Wrap a mesher so every input and its output can optionally be captured as JSON. */
    public static TriangleMesher capturing(TriangleMesher delegate, String mesherName) {
        return new CapturingTriangleMesher(delegate, mesherName);
    }

    /** Wrap a mesher so every output is checked against the structural contract. */
    public static TriangleMesher validating(TriangleMesher delegate) {
        return new ValidatingTriangleMesher(delegate);
    }

    /** Validates both outputs and throws when their meshes differ after normalizing ordering. */
    public static TriangleMesher comparing(TriangleMesher primary, TriangleMesher reference) {
        return comparing(primary, reference, differences -> {
            throw new MeshContractException("mesher outputs differ", differences);
        });
    }

    /** Reports validation or mesh differences through a handler and returns the primary output. */
    public static TriangleMesher comparing(TriangleMesher primary, TriangleMesher reference,
                                          Consumer<List<String>> differencesHandler) {
        return new ComparingTriangleMesher(primary, reference, differencesHandler);
    }

    /**
     * Run {@code primary} against {@code reference}, throwing if the primary
     * mesh violates the contract (strict shadow mode).
     */
    public static TriangleMesher differential(TriangleMesher primary,
                                              TriangleMesher reference) {
        return differential(primary, reference, throwingDivergenceHandler());
    }

    /** Run {@code primary} against {@code reference} with a custom divergence handler. */
    public static TriangleMesher differential(TriangleMesher primary,
                                              TriangleMesher reference,
                                              DivergenceHandler handler) {
        return new DifferentialTriangleMesher(primary, reference, handler);
    }

    /** A {@link DivergenceHandler} that throws {@link MeshContractException}. */
    public static DivergenceHandler throwingDivergenceHandler() {
        return (input, primaryViolations, referenceViolations) -> {
            throw new MeshContractException(
                    "primary mesher diverged from the contract", primaryViolations);
        };
    }

}
