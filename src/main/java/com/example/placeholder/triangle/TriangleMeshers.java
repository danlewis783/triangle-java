package com.example.placeholder.triangle;

import com.example.placeholder.triangle.impl.CapturingTriangleMesher;
import com.example.placeholder.triangle.impl.ComparingTriangleMesher;
import com.example.placeholder.triangle.impl.DifferentialTriangleMesher;
import com.example.placeholder.triangle.impl.ValidatingTriangleMesher;
import com.example.placeholder.triangle.impl.java.JavaTriangleMesher;
import com.example.placeholder.triangle.impl.jna.JnaTriangleMesher;
import com.example.placeholder.triangle.impl.jni.JniTriangleMesher;
import com.example.placeholder.triangle.impl.swig.SwigTriangleMesher;

import java.util.List;
import java.util.function.Consumer;

/**
 * Factory for {@link TriangleMesher} implementations and decorators. The consumer depends only on this and {@link
 * TriangleMesher}; the concrete implementations stay in {@code com.example.placeholder.triangle.impl} and its
 * subpackages: {@code java} (pure Java), and {@code jna}, {@code jni}, and {@code swig} (the bindings to the native
 * Triangle library).
 */
public final class TriangleMeshers {

    private TriangleMeshers() {}

    /** The JNA binding to the native Triangle library (the vendored {@code triangle.dll}). */
    public static TriangleMesher jnaMesher() {
        return new JnaTriangleMesher();
    }

    /** The JNI binding to the native Triangle library: hand-written C glue in {@code trianglejni.dll}. */
    public static TriangleMesher jniMesher() {
        return new JniTriangleMesher();
    }

    /** The SWIG binding to the native Triangle library: generated glue in {@code triangleswig.dll}. */
    public static TriangleMesher swigMesher() {
        return new SwigTriangleMesher();
    }

    /** The pure-Java implementation (constrained Delaunay + Ruppert refinement). */
    public static TriangleMesher javaMesher() {
        return new JavaTriangleMesher();
    }

    /** Wrap a mesher so every input can optionally be captured as a Triangle {@code .poly} file. */
    public static TriangleMesher capturing(TriangleMesher delegate, String mesherName) {
        return new CapturingTriangleMesher(delegate, mesherName);
    }

    /** Wrap a mesher so every output is checked against the structural contract. */
    public static TriangleMesher validating(TriangleMesher delegate) {
        return new ValidatingTriangleMesher(delegate);
    }

    /** Validates both outputs and throws when their meshes differ after normalizing ordering. */
    public static TriangleMesher comparing(TriangleMesher primary, TriangleMesher reference) {
        return comparing(
                primary,
                reference,
                differences -> {
                    throw new MeshContractException("mesher outputs differ", differences);
                });
    }

    /** Reports validation or mesh differences through a handler and returns the primary output. */
    public static TriangleMesher comparing(
            TriangleMesher primary, TriangleMesher reference, Consumer<List<String>> differencesHandler) {
        return new ComparingTriangleMesher(primary, reference, differencesHandler);
    }

    /**
     * Run {@code primary} against {@code reference}, throwing if the primary mesh violates the contract or its output
     * is not the reference's, value for value (strict shadow mode).
     */
    public static TriangleMesher differential(TriangleMesher primary, TriangleMesher reference) {
        return differential(primary, reference, throwingDivergenceHandler());
    }

    /** Run {@code primary} against {@code reference} with a custom divergence handler. */
    public static TriangleMesher differential(
            TriangleMesher primary, TriangleMesher reference, DivergenceHandler handler) {
        return new DifferentialTriangleMesher(primary, reference, handler);
    }

    /** A {@link DivergenceHandler} that throws {@link MeshContractException} on either kind of divergence. */
    public static DivergenceHandler throwingDivergenceHandler() {
        return new DivergenceHandler() {
            @Override
            public void onContractDivergence(
                    TriangleMesherInput input, List<String> primaryViolations, List<String> referenceViolations) {
                throw new MeshContractException("primary mesher diverged from the contract", primaryViolations);
            }

            @Override
            public void onOutputDivergence(TriangleMesherInput input, List<String> differences) {
                throw new MeshContractException("primary mesher's output differs from the reference's", differences);
            }
        };
    }
}
