package com.example.placeholder.triangle.fixtures;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The fixture files on the classpath as {@link Path}s, whether they are in a directory or in this project's jar,
 * which is how other projects' tests and benchmarks see them.
 */
public final class FixtureFiles {

    private FixtureFiles() {}

    /**
     * The {@code .poly} files in a resource directory, sorted by name.
     *
     * @param directory the directory's absolute resource name, such as {@code /regression}
     * @return the files, never empty
     * @throws IllegalStateException if the directory is not on the classpath or holds no {@code .poly} file
     */
    public static List<Path> polyFiles(String directory) {
        List<Path> files;
        try (Stream<Path> listing = Files.list(resource(directory))) {
            files = listing.filter(p -> p.getFileName().toString().endsWith(".poly"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot list " + directory, e);
        }
        if (files.isEmpty()) {
            throw new IllegalStateException("no .poly file in " + directory);
        }
        return files;
    }

    /**
     * A resource as a path. A resource in a jar gets a path in the jar's zip file system, which stays open.
     *
     * @param name the resource's absolute name, such as {@code /regression/rectangle-solid-with-hole.poly}
     * @return the path
     * @throws IllegalStateException if the resource is not on the classpath
     */
    public static Path resource(String name) {
        URL url = FixtureFiles.class.getResource(name);
        if (url == null) {
            throw new IllegalStateException(name + " is not on the classpath");
        }
        try {
            URI uri = url.toURI();
            if (uri.getScheme().equals("jar")) {
                openZipFileSystem(uri);
            }
            return Paths.get(uri);
        } catch (URISyntaxException e) {
            throw new IllegalStateException("cannot resolve " + url, e);
        }
    }

    private static synchronized void openZipFileSystem(URI uri) {
        try {
            FileSystems.getFileSystem(uri);
        } catch (FileSystemNotFoundException e) {
            try {
                FileSystems.newFileSystem(uri, Collections.<String, Object>emptyMap());
            } catch (IOException e2) {
                throw new UncheckedIOException("cannot open " + uri, e2);
            }
        }
    }
}
