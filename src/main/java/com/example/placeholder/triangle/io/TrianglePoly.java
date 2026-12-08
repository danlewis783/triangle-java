package com.example.placeholder.triangle.io;

import com.example.placeholder.triangle.TriangleMesherInput;
import com.example.placeholder.triangle.impl.NativeTriangle;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads and writes a {@link TriangleMesherInput} as a Triangle {@code .poly} file, the format native Triangle's
 * command-line program reads, so a captured input replays there unchanged. This is the form of every captured input
 * and of the regression fixtures.
 * <p>
 * A written file opens with comments giving the switches the native bindings pass for the input ({@link
 * NativeTriangle#switches}), for example:
 * <pre>
 * # Triangle .poly input written by triangle-java. Replay it in native Triangle with:
 * #   triangle -pq33.0AanzQ case.poly
 * # switches: pq33.0AanzQ
 * </pre>
 * The reader takes {@link TriangleMesherInput#minAngleDegrees} from {@code q} and {@link TriangleMesherInput#quiet}
 * from {@code Q} in that switches line; a file without one reads with no angle bound and quiet on. The rest is plain
 * {@code .poly}: vertices, segments with their markers, holes, and regions, each with an attribute and a maximum area.
 * <p>
 * Vertices are written zero-based with no attributes or markers, and coordinates with {@link Double#toString}, so they
 * read back exactly. The reader also accepts one-based numbering (the first vertex's number sets the base, as in
 * Triangle) and skips vertex attributes and markers.
 */
public final class TrianglePoly {

    private static final Pattern SWITCHES = Pattern.compile("^\\s*#\\s*switches:\\s*(\\S+)");

    private TrianglePoly() {}

    /**
     * Writes {@code input} to {@code path}, creating its parent directories.
     *
     * @throws IllegalArgumentException if an array's length does not match its count
     */
    public static void write(Path path, TriangleMesherInput input) {
        validate(input);
        String switches = NativeTriangle.switches(input);
        StringBuilder b = new StringBuilder();
        b.append("# Triangle .poly input written by triangle-java. Replay it in native Triangle with:\n");
        b.append("#   triangle -").append(switches).append(' ').append(path.getFileName()).append('\n');
        b.append("# switches: ").append(switches).append('\n');

        b.append("# vertices: count, dimension, attributes, markers; then index x y\n");
        b.append(input.numberOfPoints).append(" 2 0 0\n");
        for (int i = 0; i < input.numberOfPoints; i++) {
            b.append(i).append(' ').append(input.pointList[2 * i]).append(' ').append(input.pointList[2 * i + 1]);
            b.append('\n');
        }

        int[] markers = input.segmentMarkerList;
        boolean hasMarkers = markers != null && markers.length > 0;
        b.append("# segments: count, markers; then index a b").append(hasMarkers ? " marker\n" : "\n");
        b.append(input.numberOfSegments).append(hasMarkers ? " 1\n" : " 0\n");
        int[] segments = input.segmentList;
        for (int s = 0; s < input.numberOfSegments; s++) {
            b.append(s).append(' ').append(segments[2 * s]).append(' ').append(segments[2 * s + 1]);
            if (hasMarkers) {
                b.append(' ').append(markers[s]);
            }
            b.append('\n');
        }

        b.append("# holes: count; then index x y\n");
        b.append(input.numberOfHoles).append('\n');
        double[] holes = input.holeList;
        for (int h = 0; h < input.numberOfHoles; h++) {
            b.append(h).append(' ').append(holes[2 * h]).append(' ').append(holes[2 * h + 1]).append('\n');
        }

        b.append("# regions: count; then index x y attribute maxArea\n");
        b.append(input.numberOfRegions).append('\n');
        double[] regions = input.regionList;
        for (int r = 0; r < input.numberOfRegions; r++) {
            b.append(r);
            for (int k = 0; k < 4; k++) {
                b.append(' ').append(regions[4 * r + k]);
            }
            b.append('\n');
        }

        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(path, b.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("failed to write " + path, e);
        }
    }

    /**
     * Reads the input in the {@code .poly} file at {@code path}.
     *
     * @throws IllegalArgumentException if the file is not a two-dimensional {@code .poly} file
     */
    public static TriangleMesherInput read(Path path) {
        List<String> lines;
        try {
            lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read " + path, e);
        }
        try {
            return parse(lines);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("malformed .poly file " + path + ": " + e.getMessage(), e);
        }
    }

    private static TriangleMesherInput parse(List<String> lines) {
        TriangleMesherInput in = new TriangleMesherInput();
        in.quiet = true;
        List<String> tokens = new ArrayList<>();
        for (String line : lines) {
            Matcher m = SWITCHES.matcher(line);
            if (m.find()) {
                applySwitches(m.group(1), in);
            }
            int hash = line.indexOf('#');
            String data = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (!data.isEmpty()) {
                for (String t : data.split("\\s+")) {
                    tokens.add(t);
                }
            }
        }
        Tokens t = new Tokens(tokens);

        int n = t.nextInt("vertex count");
        int dimension = t.nextInt("dimension");
        if (dimension != 2) {
            throw new IllegalArgumentException("dimension is " + dimension + ", not 2");
        }
        int attributes = t.nextInt("vertex attribute count");
        int vertexMarkers = t.nextInt("vertex marker count");
        in.numberOfPoints = n;
        in.pointList = new double[2 * n];
        int base = 0;
        for (int i = 0; i < n; i++) {
            int number = t.nextInt("vertex number");
            if (i == 0) {
                base = number;
            }
            in.pointList[2 * i] = t.nextDouble("vertex x");
            in.pointList[2 * i + 1] = t.nextDouble("vertex y");
            t.skip(attributes + vertexMarkers);
        }

        int ns = t.nextInt("segment count");
        boolean hasMarkers = t.nextInt("segment marker count") > 0;
        in.numberOfSegments = ns;
        if (ns > 0) {
            in.segmentList = new int[2 * ns];
            in.segmentMarkerList = hasMarkers ? new int[ns] : null;
        }
        for (int s = 0; s < ns; s++) {
            t.nextInt("segment number");
            in.segmentList[2 * s] = t.nextInt("segment endpoint") - base;
            in.segmentList[2 * s + 1] = t.nextInt("segment endpoint") - base;
            if (hasMarkers) {
                in.segmentMarkerList[s] = t.nextInt("segment marker");
            }
        }

        in.numberOfHoles = t.nextInt("hole count");
        in.holeList = in.numberOfHoles > 0 ? readRows(t, in.numberOfHoles, 2, "hole") : null;

        /* The region section is optional in .poly. */
        in.numberOfRegions = t.hasNext() ? t.nextInt("region count") : 0;
        in.regionList = in.numberOfRegions > 0 ? readRows(t, in.numberOfRegions, 4, "region") : null;

        if (t.hasNext()) {
            throw new IllegalArgumentException("unexpected data after the regions: " + t.next());
        }
        return in;
    }

    /** Reads {@code count} rows of an index followed by {@code width} numbers, without the indices. */
    private static double[] readRows(Tokens t, int count, int width, String what) {
        double[] rows = new double[count * width];
        for (int r = 0; r < count; r++) {
            t.nextInt(what + " number");
            for (int k = 0; k < width; k++) {
                rows[width * r + k] = t.nextDouble(what + " value");
            }
        }
        return rows;
    }

    /**
     * Sets the angle bound from {@code q} and quiet mode from {@code Q}. As in Triangle, the number after {@code q} is
     * digits and dots, and a bare {@code q} means 20 degrees.
     */
    private static void applySwitches(String switches, TriangleMesherInput in) {
        in.quiet = switches.indexOf('Q') >= 0;
        int q = switches.indexOf('q');
        if (q >= 0) {
            int end = q + 1;
            while (end < switches.length()
                    && (Character.isDigit(switches.charAt(end)) || switches.charAt(end) == '.')) {
                end++;
            }
            in.minAngleDegrees = end > q + 1 ? Double.parseDouble(switches.substring(q + 1, end)) : 20.0;
        }
    }

    private static void validate(TriangleMesherInput in) {
        check("pointList", in.pointList, 2 * in.numberOfPoints);
        check("segmentList", in.segmentList, 2 * in.numberOfSegments);
        int[] markers = in.segmentMarkerList;
        if (markers != null && markers.length != 0 && markers.length != in.numberOfSegments) {
            throw new IllegalArgumentException(
                    "segmentMarkerList length " + markers.length + " does not match numberOfSegments "
                            + in.numberOfSegments);
        }
        check("holeList", in.holeList, 2 * in.numberOfHoles);
        check("regionList", in.regionList, 4 * in.numberOfRegions);
    }

    private static void check(String name, @Nullable Object array, int expected) {
        int length = array == null ? 0
                : array instanceof int[] ? ((int[]) array).length
                : ((double[]) array).length;
        if (length != expected) {
            throw new IllegalArgumentException(name + " length " + length + " does not match its count (needs "
                    + expected + ")");
        }
    }

    /** The data tokens in order, comments removed. */
    private static final class Tokens {

        private final List<String> tokens;
        private int next;

        Tokens(List<String> tokens) {
            this.tokens = tokens;
        }

        boolean hasNext() {
            return next < tokens.size();
        }

        String next() {
            return tokens.get(next++);
        }

        int nextInt(String what) {
            return Integer.parseInt(take(what));
        }

        double nextDouble(String what) {
            return Double.parseDouble(take(what));
        }

        void skip(int count) {
            for (int i = 0; i < count; i++) {
                take("vertex attribute or marker");
            }
        }

        private String take(String what) {
            if (!hasNext()) {
                throw new IllegalArgumentException("file ends where the " + what + " should be");
            }
            return next();
        }
    }
}
