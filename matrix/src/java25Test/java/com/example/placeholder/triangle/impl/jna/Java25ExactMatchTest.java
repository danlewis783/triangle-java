package com.example.placeholder.triangle.impl.jna;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.example.placeholder.triangle.impl.java25.Triangle;
import com.example.placeholder.triangle.impl.java25.TriangleException;
import com.example.placeholder.triangle.impl.jna.ExactCases.Case;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The Java 25 port of Triangle against native Triangle (the bundled light build, through JNA), on
 * {@link ExactMatchTest}'s cases: for every case, the same status, and on success every count and every output array
 * identical, bit for bit.
 * <p>
 * Set the system property {@code triangle.exact.filter} (Gradle: {@code -PexactFilter=...}) to run only the cases
 * whose name contains it.
 */
@Tag("exact")
class Java25ExactMatchTest {

    private static final int REPORTED = 8;

    /** The thread counts the cases cycle through when the port divides the work among threads. */
    private static final int[] THREADS = {2, 3, 5, 16};

    @TestFactory
    Stream<DynamicTest> portMatchesNativeTriangle() {
        return tests(false);
    }

    /**
     * The same cases with the port dividing even the smallest inputs among several threads, the number varying from
     * case to case. The result must not depend on it.
     */
    @TestFactory
    Stream<DynamicTest> portMatchesNativeTriangleOnSeveralThreads() {
        return tests(true);
    }

    private static Stream<DynamicTest> tests(boolean threaded) {
        var filter = System.getProperty("triangle.exact.filter", "");
        var groups = ExactCases.all().stream()
                .filter(c -> c.name.contains(filter))
                .collect(Collectors.groupingBy(c -> c.group, LinkedHashMap::new, Collectors.toList()));
        return groups.entrySet().stream()
                .map(group -> dynamicTest(group.getKey(), () -> checkGroup(group.getValue(), threaded)));
    }

    private static void checkGroup(List<Case> cases, boolean threaded) throws ReflectiveOperationException {
        var grain = grain();
        var saved = grain.get();
        if (threaded) {
            grain.set(4);
        }
        try {
            var failures = new ArrayList<String>();
            var failed = 0;
            for (var i = 0; i < cases.size(); i++) {
                var c = cases.get(i);
                /* T is the port's own switch; native Triangle ignores it. */
                var extra = threaded ? "T" + THREADS[(i + 1) % THREADS.length] : "";
                var problems = compare(c, c.switches + extra);
                if (!problems.isEmpty()) {
                    failed++;
                    if (failures.size() < REPORTED) {
                        failures.add(c.name + extra + ": " + String.join("; ", problems));
                    }
                }
            }
            assertThat(failures)
                    .as("%d of %d cases differ; the first %d", failed, cases.size(), REPORTED)
                    .isEmpty();
        } finally {
            grain.set(saved);
        }
    }

    /** The port's threshold for dividing work among threads. */
    private static AtomicInteger grain() throws ReflectiveOperationException {
        var field = Class.forName("com.example.placeholder.triangle.impl.java25.DivConq").getDeclaredField("GRAIN");
        field.setAccessible(true);
        return (AtomicInteger) field.get(null);
    }

    /** What the port did with a case. */
    private sealed interface Outcome {

        record Meshed(Triangle.Output output) implements Outcome {}

        record Failed(int status) implements Outcome {}

        record Threw(Throwable thrown) implements Outcome {}
    }

    private static Outcome triangulate(String switches, Triangle.Input input) {
        try {
            return new Outcome.Meshed(Triangle.triangulate(switches, input));
        } catch (TriangleException e) {
            return new Outcome.Failed(e.code());
        } catch (RuntimeException | StackOverflowError e) {
            return new Outcome.Threw(e);
        }
    }

    /** The differences between the port's result for the case and native Triangle's. */
    private static List<String> compare(Case c, String portSwitches) {
        var reference = ExactMatchTest.Reference.triangulate(c.switches, c.input);
        return switch (triangulate(portSwitches, input(c.input))) {
            case Outcome.Threw(var thrown) -> List.of("port threw " + thrown + where(thrown));
            case Outcome.Failed(var status) when status == reference.status -> List.of();
            case Outcome.Failed(var status) -> List.of("status: port " + status + ", native " + reference.status);
            case Outcome.Meshed(_) when reference.status != 0 ->
                    List.of("status: port 0, native " + reference.status);
            case Outcome.Meshed(var ours) -> differences(ours, reference.output);
        };
    }

    /** The Java 8 port's input, which ExactCases builds, as the Java 25 port's. */
    private static Triangle.Input input(com.example.placeholder.triangle.impl.java.Triangle.Input in) {
        return Triangle.Input.of(in.points)
                .withPointAttributes(in.numPointAttributes, in.pointAttributes)
                .withPointMarkers(in.pointMarkers)
                .withSegments(in.segments, in.segmentMarkers)
                .withHoles(in.holes)
                .withRegions(in.regions);
    }

    private static String where(Throwable e) {
        var trace = e.getStackTrace();
        var where = new StringBuilder();
        for (var i = 0; i < Math.min(4, trace.length); i++) {
            where.append(i == 0 ? " at " : " < ").append(trace[i].getMethodName())
                    .append(':').append(trace[i].getLineNumber());
        }
        return where.toString();
    }

    private static List<String> differences(
            Triangle.Output ours, com.example.placeholder.triangle.impl.java.Triangle.Output theirs) {
        var problems = new ArrayList<String>();
        count(problems, "numPoints", ours.numPoints(), theirs.numPoints);
        count(problems, "numPointAttributes", ours.numPointAttributes(), theirs.numPointAttributes);
        count(problems, "numTriangles", ours.numTriangles(), theirs.numTriangles);
        count(problems, "numTriangleAttributes", ours.numTriangleAttributes(), theirs.numTriangleAttributes);
        count(problems, "numSegments", ours.numSegments(), theirs.numSegments);
        count(problems, "numEdges", ours.numEdges(), theirs.numEdges);
        same(problems, "points", ours.points(), theirs.points);
        same(problems, "pointAttributes", ours.pointAttributes(), theirs.pointAttributes);
        same(problems, "pointMarkers", ours.pointMarkers(), theirs.pointMarkers);
        same(problems, "triangles", ours.triangles(), theirs.triangles);
        same(problems, "triangleAttributes", ours.triangleAttributes(), theirs.triangleAttributes);
        same(problems, "neighbors", ours.neighbors(), theirs.neighbors);
        same(problems, "segments", ours.segments(), theirs.segments);
        same(problems, "segmentMarkers", ours.segmentMarkers(), theirs.segmentMarkers);
        same(problems, "edges", ours.edges(), theirs.edges);
        same(problems, "edgeMarkers", ours.edgeMarkers(), theirs.edgeMarkers);
        return problems;
    }

    private static void count(List<String> problems, String what, int ours, int theirs) {
        if (ours != theirs) {
            problems.add(what + ": port " + ours + ", native " + theirs);
        }
    }

    private static void same(List<String> problems, String what, double[] ours, double[] theirs) {
        if (bothThere(problems, what, ours, theirs) && !Arrays.equals(ours, theirs)) {
            problems.add(what + ": " + firstDifference(ours.length, theirs.length,
                    i -> Double.doubleToRawLongBits(ours[i]) != Double.doubleToRawLongBits(theirs[i]),
                    i -> ours[i] + " vs " + theirs[i]));
        }
    }

    private static void same(List<String> problems, String what, int[] ours, int[] theirs) {
        if (bothThere(problems, what, ours, theirs) && !Arrays.equals(ours, theirs)) {
            problems.add(what + ": " + firstDifference(ours.length, theirs.length, i -> ours[i] != theirs[i],
                    i -> ours[i] + " vs " + theirs[i]));
        }
    }

    /**
     * Are both arrays there to compare? An array of nothing may come back as NULL from one side and empty from the
     * other; any other null is a problem.
     */
    private static boolean bothThere(List<String> problems, String what, Object ours, Object theirs) {
        if (ours != null && theirs != null) {
            return true;
        }
        if (length(ours) != 0 || length(theirs) != 0) {
            problems.add(what + ": port null=" + (ours == null) + ", native null=" + (theirs == null));
        }
        return false;
    }

    private static int length(Object array) {
        return switch (array) {
            case null -> 0;
            case double[] doubles -> doubles.length;
            case int[] ints -> ints.length;
            default -> throw new IllegalArgumentException("not an array of doubles or ints: " + array);
        };
    }

    private static String firstDifference(
            int ours, int theirs, IntPredicate differs, IntFunction<String> describe) {
        if (ours != theirs) {
            return "length " + ours + " vs " + theirs;
        }
        var first = -1;
        var count = 0;
        for (var i = 0; i < ours; i++) {
            if (differs.test(i)) {
                count++;
                if (first < 0) {
                    first = i;
                }
            }
        }
        return count + " of " + ours + " differ, first at [" + first + "]: port vs native " + describe.apply(first);
    }
}
