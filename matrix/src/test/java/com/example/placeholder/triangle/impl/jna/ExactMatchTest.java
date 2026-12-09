package com.example.placeholder.triangle.impl.jna;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import com.example.placeholder.triangle.impl.java.Triangle;
import com.example.placeholder.triangle.impl.java.TriangleException;
import com.example.placeholder.triangle.impl.jna.ExactCases.Case;
import com.sun.jna.Memory;
import com.sun.jna.Pointer;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The Java port of Triangle against native Triangle (the bundled light build, through JNA): for every case, the same
 * status, and on success every count and every output array identical, bit for bit.
 * <p>
 * Set the system property {@code triangle.exact.filter} (Gradle: {@code -PexactFilter=...}) to run only the cases
 * whose name contains it.
 */
@Tag("exact")
class ExactMatchTest {

    private static final int REPORTED = 8;

    @TestFactory
    List<DynamicTest> portMatchesNativeTriangle() {
        return tests(false);
    }

    /**
     * The same cases with the port dividing even the smallest inputs among several threads, the number varying from
     * case to case. The result must not depend on it.
     */
    @TestFactory
    List<DynamicTest> portMatchesNativeTriangleOnSeveralThreads() {
        return tests(true);
    }

    private static List<DynamicTest> tests(boolean threaded) {
        String filter = System.getProperty("triangle.exact.filter", "");
        Map<String, List<Case>> groups = new LinkedHashMap<>();
        for (Case c : ExactCases.all()) {
            if (c.name.contains(filter)) {
                groups.computeIfAbsent(c.group, g -> new ArrayList<>()).add(c);
            }
        }
        int[] threads = {2, 3, 5, 16};
        List<DynamicTest> tests = new ArrayList<>();
        for (Map.Entry<String, List<Case>> group : groups.entrySet()) {
            tests.add(dynamicTest(group.getKey(), () -> {
                AtomicInteger grain = grain();
                int saved = grain.get();
                if (threaded) {
                    grain.set(4);
                }
                try {
                    List<String> failures = new ArrayList<>();
                    int failed = 0;
                    int ran = 0;
                    for (Case c : group.getValue()) {
                        ran++;
                        /* T is the port's own switch; native Triangle ignores it. */
                        String extra = threaded ? "T" + threads[ran % threads.length] : "";
                        List<String> problems = compare(c, c.switches + extra);
                        if (!problems.isEmpty()) {
                            failed++;
                            if (failures.size() < REPORTED) {
                                failures.add(c.name + extra + ": " + String.join("; ", problems));
                            }
                        }
                    }
                    assertThat(failures)
                            .as("%d of %d cases differ; the first %d", failed, group.getValue().size(), REPORTED)
                            .isEmpty();
                } finally {
                    grain.set(saved);
                }
            }));
        }
        return tests;
    }

    /** The port's threshold for dividing work among threads. */
    private static AtomicInteger grain() throws ReflectiveOperationException {
        Field field = Class.forName("com.example.placeholder.triangle.impl.java.DivConq").getDeclaredField("GRAIN");
        field.setAccessible(true);
        return (AtomicInteger) field.get(null);
    }

    static List<String> compare(Case c) {
        return compare(c, c.switches);
    }
    /** The differences between the port's result for the case and native Triangle's. */
    static List<String> compare(Case c, String portSwitches) {
        List<String> problems = new ArrayList<>();
        Result reference = Reference.triangulate(c.switches, c.input);
        Result port;
        try {
            port = new Result(0, Triangle.triangulate(portSwitches, c.input));
        } catch (TriangleException e) {
            port = new Result(e.code(), null);
        } catch (RuntimeException | StackOverflowError e) {
            StringBuilder where = new StringBuilder("port threw ").append(e);
            StackTraceElement[] trace = e.getStackTrace();
            for (int i = 0; i < Math.min(4, trace.length); i++) {
                where.append(i == 0 ? " at " : " < ").append(trace[i].getMethodName())
                        .append(':').append(trace[i].getLineNumber());
            }
            problems.add(where.toString());
            return problems;
        }
        if (port.status != reference.status) {
            problems.add("status: port " + port.status + ", native " + reference.status);
            return problems;
        }
        Triangle.Output ours = port.output;
        Triangle.Output theirs = reference.output;
        if (ours == null || theirs == null) {
            return problems;
        }
        count(problems, "numPoints", ours.numPoints, theirs.numPoints);
        count(problems, "numPointAttributes", ours.numPointAttributes, theirs.numPointAttributes);
        count(problems, "numTriangles", ours.numTriangles, theirs.numTriangles);
        count(problems, "numTriangleAttributes", ours.numTriangleAttributes, theirs.numTriangleAttributes);
        count(problems, "numSegments", ours.numSegments, theirs.numSegments);
        count(problems, "numEdges", ours.numEdges, theirs.numEdges);
        same(problems, "points", ours.points, theirs.points);
        same(problems, "pointAttributes", ours.pointAttributes, theirs.pointAttributes);
        same(problems, "pointMarkers", ours.pointMarkers, theirs.pointMarkers);
        same(problems, "triangles", ours.triangles, theirs.triangles);
        same(problems, "triangleAttributes", ours.triangleAttributes, theirs.triangleAttributes);
        same(problems, "neighbors", ours.neighbors, theirs.neighbors);
        same(problems, "segments", ours.segments, theirs.segments);
        same(problems, "segmentMarkers", ours.segmentMarkers, theirs.segmentMarkers);
        same(problems, "edges", ours.edges, theirs.edges);
        same(problems, "edgeMarkers", ours.edgeMarkers, theirs.edgeMarkers);
        return problems;
    }

    private static void count(List<String> problems, String what, int ours, int theirs) {
        if (ours != theirs) {
            problems.add(what + ": port " + ours + ", native " + theirs);
        }
    }

    private static void same(List<String> problems, String what, double [] ours, double [] theirs) {
        if (ours == null || theirs == null) {
            /* An array of nothing may come back as NULL from one side and empty from the other. */
            if ((ours == null ? 0 : ours.length) != 0 || (theirs == null ? 0 : theirs.length) != 0) {
                problems.add(what + ": port null=" + (ours == null) + ", native null=" + (theirs == null));
            }
            return;
        }
        if (!Arrays.equals(ours, theirs)) {
            problems.add(what + ": " + firstDifference(ours.length, theirs.length, i -> ours[i] != theirs[i]
                    || Double.doubleToRawLongBits(ours[i]) != Double.doubleToRawLongBits(theirs[i]),
                    i -> ours[i] + " vs " + theirs[i]));
        }
    }

    private static void same(List<String> problems, String what, int [] ours, int [] theirs) {
        if (ours == null || theirs == null) {
            if ((ours == null ? 0 : ours.length) != 0 || (theirs == null ? 0 : theirs.length) != 0) {
                problems.add(what + ": port null=" + (ours == null) + ", native null=" + (theirs == null));
            }
            return;
        }
        if (!Arrays.equals(ours, theirs)) {
            problems.add(what + ": " + firstDifference(ours.length, theirs.length, i -> ours[i] != theirs[i],
                    i -> ours[i] + " vs " + theirs[i]));
        }
    }

    private interface IndexTest {
        boolean differs(int i);
    }

    private interface IndexText {
        String describe(int i);
    }

    private static String firstDifference(int ours, int theirs, IndexTest differs, IndexText describe) {
        if (ours != theirs) {
            return "length " + ours + " vs " + theirs;
        }
        int first = -1;
        int count = 0;
        for (int i = 0; i < ours; i++) {
            if (differs.differs(i)) {
                count++;
                if (first < 0) {
                    first = i;
                }
            }
        }
        return count + " of " + ours + " differ, first at [" + first + "]: port vs native " + describe.describe(first);
    }

    /** A status, and the output when it is 0. */
    static final class Result {

        final int status;
        final Triangle.Output output;

        Result(int status, Triangle.Output output) {
            this.status = status;
            this.output = output;
        }
    }

    /** Native Triangle through JNA, with every array of the output read back. */
    static final class Reference {

        private Reference() {}

        static Result triangulate(String switches, Triangle.Input input) {
            List<Memory> owned = new ArrayList<>();
            TriangulateIO in = new TriangulateIO();
            TriangulateIO out = new TriangulateIO();
            try {
                int n = input.points.length / 2;
                in.pointlist = doubles(input.points, owned);
                in.numberofpoints = n;
                in.numberofpointattributes = input.numPointAttributes;
                in.pointattributelist = doubles(input.pointAttributes, owned);
                in.pointmarkerlist = ints(input.pointMarkers, owned);
                in.segmentlist = ints(input.segments, owned);
                in.segmentmarkerlist = ints(input.segmentMarkers, owned);
                in.numberofsegments = input.segments.length / 2;
                in.holelist = doubles(input.holes, owned);
                in.numberofholes = input.holes.length / 2;
                in.regionlist = doubles(input.regions, owned);
                in.numberofregions = input.regions.length / 4;

                int status = TriangleLibrary.bundled().triangulate(switches, in, out, null);
                if (status != TriangleLibrary.TRIANGLE_OK) {
                    return new Result(status, null);
                }
                Triangle.Output r = new Triangle.Output();
                r.numPoints = out.numberofpoints;
                r.numPointAttributes = out.numberofpointattributes;
                r.numTriangles = out.numberoftriangles;
                r.numTriangleAttributes = out.numberoftriangleattributes;
                r.numSegments = out.numberofsegments;
                r.numEdges = out.numberofedges;
                int p = out.numberofpoints;
                int t = out.numberoftriangles;
                int s = out.numberofsegments;
                int e = out.numberofedges;
                r.points = readDoubles(out.pointlist, 2 * p);
                r.pointAttributes = readDoubles(out.pointattributelist, p * out.numberofpointattributes);
                r.pointMarkers = readInts(out.pointmarkerlist, p);
                r.triangles = readInts(out.trianglelist, t * out.numberofcorners);
                r.triangleAttributes = readDoubles(out.triangleattributelist, t * out.numberoftriangleattributes);
                r.neighbors = readInts(out.neighborlist, 3 * t);
                r.segments = readInts(out.segmentlist, 2 * s);
                r.segmentMarkers = readInts(out.segmentmarkerlist, s);
                r.edges = readInts(out.edgelist, 2 * e);
                r.edgeMarkers = readInts(out.edgemarkerlist, e);
                /* holelist and regionlist in out are the input's own arrays, which Triangle copies over. */
                Pointer[] allocated = {
                    out.pointlist, out.pointattributelist, out.pointmarkerlist, out.trianglelist,
                    out.triangleattributelist, out.neighborlist, out.segmentlist, out.segmentmarkerlist,
                    out.edgelist, out.edgemarkerlist
                };
                for (Pointer pointer : allocated) {
                    if (pointer != null) {
                        TriangleLibrary.bundled().trifree(pointer);
                    }
                }
                return new Result(0, r);
            } finally {
                for (Memory m : owned) {
                    m.close();
                }
            }
        }

        private static Memory doubles(double [] data, List<Memory> owned) {
            if (data == null || data.length == 0) {
                return null;
            }
            Memory m = new Memory((long) data.length * Double.BYTES);
            m.write(0, data, 0, data.length);
            owned.add(m);
            return m;
        }

        private static Memory ints(int [] data, List<Memory> owned) {
            if (data == null || data.length == 0) {
                return null;
            }
            Memory m = new Memory((long) data.length * Integer.BYTES);
            m.write(0, data, 0, data.length);
            owned.add(m);
            return m;
        }

        private static double [] readDoubles(Pointer pointer, int count) {
            return pointer == null ? null : pointer.getDoubleArray(0, count);
        }

        private static int [] readInts(Pointer pointer, int count) {
            return pointer == null ? null : pointer.getIntArray(0, count);
        }
    }
}
