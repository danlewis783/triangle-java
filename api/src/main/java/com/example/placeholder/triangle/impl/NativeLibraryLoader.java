package com.example.placeholder.triangle.impl;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Loads a native library bundled on the classpath, or a file a system property names, for the bindings that load their
 * own (JNI and SWIG); JNA does the same for {@code triangle.dll} by itself.
 * <p>
 * A bundled library is read from JNA's resource prefix for the platform (only {@code /win32-x86-64/} is bundled) and
 * copied to a directory under {@code java.io.tmpdir} named by the SHA-256 of its bytes. Every JVM that bundles the
 * same build shares that copy, and a rebuilt library gets a directory of its own. Windows cannot delete a DLL that is
 * loaded, so the copy stays for the next run instead of being deleted on exit.
 */
public final class NativeLibraryLoader {

    private NativeLibraryLoader() {}

    /**
     * Load the library the system property {@code pathProperty} names, or else the bundled library {@code name}.
     * <p>
     * A JVM binds a class's {@code native} methods to the first loaded library that has them, so the property chooses
     * the library for the whole JVM. The tests use it to run a binding with glue linked to another build of Triangle.
     *
     * @param name the bundled library's name without prefix or extension: {@code trianglejni} loads
     *     {@code trianglejni.dll}
     * @param pathProperty the system property that may name the library's file instead
     * @throws UnsatisfiedLinkError if the library cannot be found, copied, or loaded
     */
    public static void load(String name, String pathProperty) {
        String path = System.getProperty(pathProperty);
        if (path == null) {
            load(name);
        } else {
            System.load(Paths.get(path).toAbsolutePath().toString());
        }
    }

    /**
     * Load a bundled library.
     *
     * @param name the library's name without prefix or extension: {@code trianglejni} loads {@code trianglejni.dll}
     * @throws UnsatisfiedLinkError if the platform has no bundled build, or the library cannot be copied or loaded
     */
    public static void load(String name) {
        String fileName = System.mapLibraryName(name);
        String resource = "/" + resourcePrefix() + "/" + fileName;
        try {
            byte[] bytes = read(resource);
            Path dir = Paths.get(System.getProperty("java.io.tmpdir"), "triangle-jvm-native", sha256(bytes));
            Path file = dir.resolve(fileName);
            if (!Files.isRegularFile(file)) {
                extract(bytes, dir, file);
            }
            System.load(file.toAbsolutePath().toString());
        } catch (IOException e) {
            UnsatisfiedLinkError error = new UnsatisfiedLinkError("cannot extract " + resource + ": " + e);
            error.initCause(e);
            throw error;
        }
    }

    private static String resourcePrefix() {
        String os = System.getProperty("os.name", "");
        String arch = System.getProperty("os.arch", "");
        if (os.startsWith("Windows") && (arch.equals("amd64") || arch.equals("x86_64"))) {
            return "win32-x86-64";
        }
        throw new UnsatisfiedLinkError("no bundled native Triangle build for " + os + " on " + arch);
    }

    private static byte[] read(String resource) throws IOException {
        try (InputStream in = NativeLibraryLoader.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new UnsatisfiedLinkError(resource + " is not on the classpath");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[64 * 1024];
            for (int n; (n = in.read(buffer)) != -1; ) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    /**
     * Write the library to a temporary file next to {@code file}, then move it into place, so no JVM ever loads a
     * partly written copy. If another JVM got there first, its copy is the same bytes and is used instead.
     */
    private static void extract(byte[] bytes, Path dir, Path file) throws IOException {
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, file.getFileName().toString(), ".tmp");
        try {
            Files.write(temp, bytes);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            if (!Files.isRegularFile(file)) {
                throw e;
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java platform has SHA-256", e);
        }
    }
}
