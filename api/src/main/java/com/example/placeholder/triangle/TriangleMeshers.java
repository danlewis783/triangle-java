package com.example.placeholder.triangle;

import com.example.placeholder.triangle.impl.CapturingTriangleMesher;
import com.example.placeholder.triangle.impl.ComparingTriangleMesher;
import com.example.placeholder.triangle.impl.DifferentialTriangleMesher;
import com.example.placeholder.triangle.impl.ValidatingTriangleMesher;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Factory for {@link TriangleMesher} implementations and decorators. The consumer depends only on this and {@link
 * TriangleMesher}; the concrete implementations stay in {@code com.example.placeholder.triangle.impl} and its
 * subpackages: {@code java} and {@code java25} (pure Java, on Java 8 and on Java 25), and {@code jna}, {@code jni},
 * {@code swig}, and {@code ffm} (the bindings to the native Triangle library).
 * <p>
 * Each implementation comes in its own artifact, {@code triangle-java8}, {@code triangle-java25}, {@code triangle-jna},
 * {@code triangle-jni}, {@code triangle-swig}, or {@code triangle-ffm}, which depends on this one
 * ({@code triangle-api}). The methods that return one find its class on the classpath and throw
 * {@link IllegalStateException} if its artifact is not there.
 */
public final class TriangleMeshers {

    private TriangleMeshers() {}

    /** The JNA binding to the native Triangle library (the vendored {@code triangle.dll}). */
    public static TriangleMesher jnaMesher() {
        return create("com.example.placeholder.triangle.impl.jna.JnaTriangleMesher", "triangle-jna");
    }

    /**
     * The JNA binding to another build of the native Triangle library, one with triangle.h's C interface whose
     * {@code triangulate} returns a status, such as the Rust port's.
     *
     * @param library the library's file, for example {@code triangle-rust.dll}
     * @return the mesher
     * @throws UnsatisfiedLinkError if the library cannot be loaded
     */
    public static TriangleMesher jnaMesher(Path library) {
        return create("com.example.placeholder.triangle.impl.jna.JnaTriangleMesher", "triangle-jna", library);
    }

    /**
     * The JNI binding to the native Triangle library: hand-written C glue in {@code trianglejni.dll}. The system
     * property {@code triangle.jni.library} may name glue linked to another build of Triangle instead; whichever glue
     * the JVM loads first serves every JNI mesher.
     */
    public static TriangleMesher jniMesher() {
        return create("com.example.placeholder.triangle.impl.jni.JniTriangleMesher", "triangle-jni");
    }

    /**
     * The SWIG binding to the native Triangle library: generated glue in {@code triangleswig.dll}. The system property
     * {@code triangle.swig.library} may name glue linked to another build of Triangle instead; whichever glue the JVM
     * loads first serves every SWIG mesher.
     */
    public static TriangleMesher swigMesher() {
        return create("com.example.placeholder.triangle.impl.swig.SwigTriangleMesher", "triangle-swig");
    }

    /**
     * The FFM binding to a build of the native Triangle library with triangle.h's C interface whose {@code triangulate}
     * returns a status, such as the Rust port's. It needs Java 25, and the JVM warns unless it is started with
     * {@code --enable-native-access=ALL-UNNAMED}.
     *
     * @param library the library's file, for example {@code triangle-rust.dll}
     * @return the mesher
     * @throws UnsatisfiedLinkError if the library cannot be loaded
     * @throws UnsupportedClassVersionError if the JVM is older than Java 25
     */
    public static TriangleMesher ffmMesher(Path library) {
        return create("com.example.placeholder.triangle.impl.ffm.FfmTriangleMesher", "triangle-ffm", library);
    }

    /** The pure-Java implementation (constrained Delaunay + Ruppert refinement). */
    public static TriangleMesher javaMesher() {
        return create("com.example.placeholder.triangle.impl.java.JavaTriangleMesher", "triangle-java8");
    }

    /**
     * The pure-Java implementation on Java 25: the port of {@link #javaMesher()} rewritten in the language's newer
     * features, which gives the same meshes.
     *
     * @return the mesher
     * @throws UnsupportedClassVersionError if the JVM is older than Java 25
     */
    public static TriangleMesher java25Mesher() {
        return create("com.example.placeholder.triangle.impl.java25.Java25TriangleMesher", "triangle-java25");
    }

    /**
     * Creates an implementation with its public constructor that takes {@code arguments}, each of which is a
     * {@link Path}. What the constructor throws, or the class's static initializer, is thrown as is, as if the caller
     * had called the constructor.
     */
    private static TriangleMesher create(String className, String artifact, Path... arguments) {
        Class<? extends TriangleMesher> type;
        try {
            type = Class.forName(className, true, TriangleMeshers.class.getClassLoader())
                    .asSubclass(TriangleMesher.class);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(className + " is not on the classpath: add " + artifact, e);
        }
        Class<?>[] parameterTypes = new Class<?>[arguments.length];
        Arrays.fill(parameterTypes, Path.class);
        try {
            return type.getConstructor(parameterTypes).newInstance((Object[]) arguments);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new IllegalStateException("cannot create " + className, cause);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot create " + className, e);
        }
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
