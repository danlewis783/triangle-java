package com.example.placeholder.triangle.contract;

import com.example.placeholder.triangle.MeshInputException;
import com.example.placeholder.triangle.TriangleMesherInput;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Structural validation of a {@link TriangleMesherInput} - the input-side counterpart of {@link MeshValidator}, run
 * <em>before</em> meshing so a malformed DTO fails fast with a named violation instead of surfacing as deep geometric
 * confusion (or, with the JNA mesher, a process abort). Checks are purely structural and cheap relative to meshing:
 * <ol>
 *   <li>counts agree with array lengths, and no count is negative;
 *   <li>every coordinate is finite;
 *   <li>no two points share exactly the same coordinates;
 *   <li>segment endpoints are in range, no segment joins a vertex to itself, and no two segments join the same pair;
 *   <li>the quality bound, if any, is satisfiable (&lt; 60&deg;).
 * </ol>
 * Geometric well-formedness beyond this (e.g. how segments may touch) is the mesher's job; the T-junction and crossing
 * handling in the pipeline copes with vertices on segments and crossing segments by design.
 */
public final class InputValidator {

    private InputValidator() {}

    /** Returns the list of input-contract violations; empty if the input is valid. */
    public static List<String> validate(TriangleMesherInput in) {
        List<String> v = new ArrayList<>();
        checkCounts(in, v);
        if (!v.isEmpty()) {
            return v; /* array/count structure is broken: stop here */
        }
        checkCoordinates(in, v);
        checkDuplicatePoints(in, v);
        checkSegments(in, v);
        checkQuality(in, v);
        return v;
    }

    /** Throw {@link MeshInputException} if {@code in} violates the input contract. */
    public static void requireValid(TriangleMesherInput in) {
        List<String> violations = validate(in);
        if (!violations.isEmpty()) {
            throw new MeshInputException("invalid mesher input", violations);
        }
    }

    private static void checkCounts(TriangleMesherInput in, List<String> v) {
        if (in.numberOfPoints < 3) {
            v.add("points: numberOfPoints is " + in.numberOfPoints + "; at least 3 points are required");
        }
        if (in.pointList == null) {
            v.add("points: pointList is null");
        } else if (in.pointList.length < 2 * in.numberOfPoints) {
            v.add(
                    "points: pointList holds "
                            + in.pointList.length
                            + " values but numberOfPoints "
                            + in.numberOfPoints
                            + " requires "
                            + 2 * in.numberOfPoints);
        }
        if (in.numberOfSegments < 0) {
            v.add("segments: numberOfSegments is negative: " + in.numberOfSegments);
        } else if (in.numberOfSegments > 0) {
            if (in.segmentList == null) {
                v.add("segments: numberOfSegments is " + in.numberOfSegments + " but segmentList is null");
            } else if (in.segmentList.length < 2 * in.numberOfSegments) {
                v.add(
                        "segments: segmentList holds "
                                + in.segmentList.length
                                + " values but numberOfSegments "
                                + in.numberOfSegments
                                + " requires "
                                + 2 * in.numberOfSegments);
            }
            if (in.segmentMarkerList != null && in.segmentMarkerList.length < in.numberOfSegments) {
                v.add(
                        "segments: segmentMarkerList holds "
                                + in.segmentMarkerList.length
                                + " values but numberOfSegments is "
                                + in.numberOfSegments);
            }
        }
        if (in.numberOfHoles < 0) {
            v.add("holes: numberOfHoles is negative: " + in.numberOfHoles);
        } else if (in.numberOfHoles > 0) {
            if (in.holeList == null) {
                v.add("holes: numberOfHoles is " + in.numberOfHoles + " but holeList is null");
            } else if (in.holeList.length < 2 * in.numberOfHoles) {
                v.add(
                        "holes: holeList holds "
                                + in.holeList.length
                                + " values but numberOfHoles "
                                + in.numberOfHoles
                                + " requires "
                                + 2 * in.numberOfHoles);
            }
        }
        if (in.numberOfRegions < 0) {
            v.add("regions: numberOfRegions is negative: " + in.numberOfRegions);
        } else if (in.numberOfRegions > 0) {
            if (in.regionList == null) {
                v.add("regions: numberOfRegions is " + in.numberOfRegions + " but regionList is null");
            } else if (in.regionList.length < 4 * in.numberOfRegions) {
                v.add(
                        "regions: regionList holds "
                                + in.regionList.length
                                + " values but numberOfRegions "
                                + in.numberOfRegions
                                + " requires "
                                + 4 * in.numberOfRegions);
            }
        }
    }

    private static void checkCoordinates(TriangleMesherInput in, List<String> v) {
        for (int i = 0; i < in.numberOfPoints; i++) {
            double x = in.pointList[2 * i];
            double y = in.pointList[2 * i + 1];
            if (!isFinite(x) || !isFinite(y)) {
                v.add("points: point " + i + " is (" + x + ", " + y + "); coordinates must be finite");
            }
        }
        double[] holes = in.holeList;
        if (holes != null) {
            for (int i = 0; i < in.numberOfHoles; i++) {
                double x = holes[2 * i];
                double y = holes[2 * i + 1];
                if (!isFinite(x) || !isFinite(y)) {
                    v.add("holes: hole " + i + " is (" + x + ", " + y + "); coordinates must be finite");
                }
            }
        }
        double[] regions = in.regionList;
        if (regions != null) {
            for (int i = 0; i < in.numberOfRegions; i++) {
                for (int j = 0; j < 4; j++) {
                    if (Double.isNaN(regions[4 * i + j])) {
                        v.add(
                                "regions: region "
                                        + i
                                        + " has NaN in (x, y, attribute,"
                                        + " maxArea) = ("
                                        + regions[4 * i]
                                        + ", "
                                        + regions[4 * i + 1]
                                        + ", "
                                        + regions[4 * i + 2]
                                        + ", "
                                        + regions[4 * i + 3]
                                        + ")");
                        break;
                    }
                }
            }
        }
    }

    private static void checkDuplicatePoints(TriangleMesherInput in, List<String> v) {
        /* Exactly-equal coordinates only: a duplicated vertex makes insertion
        degenerate (native Triangle silently merges; this library rejects).
        Detected by sorting the point indices by coordinates, once a hash table
        has found that there is a duplicate to report. */
        if (!anyDuplicatePoint(in.pointList, in.numberOfPoints)) {
            return;
        }
        Integer[] order = new Integer[in.numberOfPoints];
        for (int i = 0; i < order.length; i++) {
            order[i] = i;
        }
        java.util.Arrays.sort(
                order,
                (a, b) -> {
                    int cx = Double.compare(in.pointList[2 * a], in.pointList[2 * b]);
                    return cx != 0 ? cx : Double.compare(in.pointList[2 * a + 1], in.pointList[2 * b + 1]);
                });
        for (int k = 1; k < order.length; k++) {
            int i = order[k - 1];
            int j = order[k];
            if (in.pointList[2 * i] == in.pointList[2 * j] && in.pointList[2 * i + 1] == in.pointList[2 * j + 1]) {
                v.add(
                        "points: point "
                                + Math.max(i, j)
                                + " duplicates point "
                                + Math.min(i, j)
                                + " at ("
                                + in.pointList[2 * i]
                                + ", "
                                + in.pointList[2 * i + 1]
                                + ")");
            }
        }
    }

    /**
     * Whether two of the first {@code n} points have equal coordinates by {@code ==}, so that {@code 0.0} equals
     * {@code -0.0} and a NaN equals nothing.
     */
    static boolean anyDuplicatePoint(double[] points, int n) {
        int capacity = Integer.highestOneBit(Math.max(2 * n, 2) - 1) << 1;
        int mask = capacity - 1;
        /* Each slot holds a point index plus one; zero is empty. */
        int[] table = new int[capacity];
        for (int i = 0; i < n; i++) {
            double x = points[2 * i];
            double y = points[2 * i + 1];
            if (x != x || y != y) {
                continue;
            }
            /* Adding 0.0 turns -0.0 into 0.0, so equal coordinates hash alike. Small integers have their low bits
            all zero, which multiplication keeps zero, so the bits are folded down with shifts (MurmurHash3's
            fmix64). */
            long h = Double.doubleToRawLongBits(x + 0.0) * 31 + Double.doubleToRawLongBits(y + 0.0);
            h ^= h >>> 33;
            h *= 0xFF51AFD7ED558CCDL;
            h ^= h >>> 33;
            h *= 0xC4CEB9FE1A85EC53L;
            h ^= h >>> 33;
            int slot = (int) h & mask;
            while (table[slot] != 0) {
                int j = table[slot] - 1;
                if (points[2 * j] == x && points[2 * j + 1] == y) {
                    return true;
                }
                slot = (slot + 1) & mask;
            }
            table[slot] = i + 1;
        }
        return false;
    }

    private static void checkSegments(TriangleMesherInput in, List<String> v) {
        int[] segs = in.segmentList;
        if (segs == null || in.numberOfSegments == 0) {
            return;
        }
        Map<Long, Integer> seen = new HashMap<>(2 * in.numberOfSegments);
        for (int s = 0; s < in.numberOfSegments; s++) {
            int a = segs[2 * s];
            int b = segs[2 * s + 1];
            if (a < 0 || a >= in.numberOfPoints || b < 0 || b >= in.numberOfPoints) {
                v.add(
                        "segments: segment "
                                + s
                                + " is ("
                                + a
                                + ", "
                                + b
                                + ") but point indices must be in [0, "
                                + in.numberOfPoints
                                + ")");
                continue;
            }
            if (a == b) {
                v.add("segments: segment " + s + " joins vertex " + a + " to itself");
                continue;
            }
            long key = ((long) Math.min(a, b) << 32) | (Math.max(a, b) & 0xffffffffL);
            Integer first = seen.putIfAbsent(key, s);
            if (first != null) {
                v.add("segments: segment " + s + " duplicates segment " + first + " (" + a + ", " + b + ")");
            }
        }
    }

    private static void checkQuality(TriangleMesherInput in, List<String> v) {
        double q = in.minAngleDegrees;
        if (Double.isNaN(q)) {
            v.add("quality: minAngleDegrees is NaN");
        } else if (q >= 60.0) {
            v.add(
                    "quality: minAngleDegrees "
                            + q
                            + " is unsatisfiable"
                            + " (no triangulation has minimum angle above 60 degrees)");
        }
    }

    private static boolean isFinite(double d) {
        return Double.isFinite(d);
    }
}
