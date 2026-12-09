package com.example.placeholder.triangle.contract;

import com.example.placeholder.triangle.TriangleMesherOutput;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Compares validated meshes using exact coordinates, independent of node, element, segment and corner ordering. Signed
 * zero coordinates are equivalent.
 * <p>
 * Distinct valid triangulations are reported as differences, including different diagonals or Steiner points.
 * Validation and mesh equality are separate checks.
 * <p>
 * {@link #identical} is the stricter check: the same arrays, value for value, in the same order.
 */
public final class MeshComparison {

    private MeshComparison() {}

    /** Returns concise differences between two meshes already checked by {@link MeshValidator}. */
    public static List<String> compare(TriangleMesherOutput primary, TriangleMesherOutput reference) {
        List<String> differences = new ArrayList<>();
        CanonicalMesh first = new CanonicalMesh(primary);
        CanonicalMesh second = new CanonicalMesh(reference);
        compare("points", first.points, second.points, differences);
        compare("triangles/regions", first.triangles, second.triangles, differences);
        compare("segments/markers", first.segments, second.segments, differences);
        compare("neighbors", first.neighbors, second.neighbors, differences);
        return differences;
    }

    /**
     * Returns the differences between two outputs field by field: every count, and every array element in order, with
     * coordinates and attributes compared bit for bit (so {@code 0.0} differs from {@code -0.0}). A missing array
     * equals an empty one.
     */
    public static List<String> identical(TriangleMesherOutput primary, TriangleMesherOutput reference) {
        List<String> differences = new ArrayList<>();
        count("numberOfPoints", primary.numberOfPoints, reference.numberOfPoints, differences);
        count("numberOfTriangles", primary.numberOfTriangles, reference.numberOfTriangles, differences);
        count("numberOfSegments", primary.numberOfSegments, reference.numberOfSegments, differences);
        same("pointList", primary.pointList, reference.pointList, differences);
        same("triangleList", primary.triangleList, reference.triangleList, differences);
        same("triangleAttributeList", primary.triangleAttributeList, reference.triangleAttributeList, differences);
        same("neighborList", primary.neighborList, reference.neighborList, differences);
        same("segmentList", primary.segmentList, reference.segmentList, differences);
        same("segmentMarkerList", primary.segmentMarkerList, reference.segmentMarkerList, differences);
        return differences;
    }

    private static void count(String name, int primary, int reference, List<String> differences) {
        if (primary != reference) {
            differences.add(name + ": primary " + primary + ", reference " + reference);
        }
    }

    private static void same(String name, double @Nullable [] primary, double @Nullable [] reference,
            List<String> differences) {
        double[] first = primary != null ? primary : new double[0];
        double[] second = reference != null ? reference : new double[0];
        if (first.length != second.length) {
            differences.add(name + ": primary length " + first.length + ", reference length " + second.length);
            return;
        }
        for (int i = 0; i < first.length; i++) {
            if (Double.doubleToLongBits(first[i]) != Double.doubleToLongBits(second[i])) {
                differences.add(name + "[" + i + "]: primary " + first[i] + ", reference " + second[i]);
                return;
            }
        }
    }

    private static void same(String name, int @Nullable [] primary, int @Nullable [] reference,
            List<String> differences) {
        int[] first = primary != null ? primary : new int[0];
        int[] second = reference != null ? reference : new int[0];
        if (first.length != second.length) {
            differences.add(name + ": primary length " + first.length + ", reference length " + second.length);
            return;
        }
        for (int i = 0; i < first.length; i++) {
            if (first[i] != second[i]) {
                differences.add(name + "[" + i + "]: primary " + first[i] + ", reference " + second[i]);
                return;
            }
        }
    }

    private static <T> void compare(String name, List<T> first, List<T> second, List<String> differences) {
        if (first.size() != second.size()) {
            differences.add(name + ": primary count " + first.size() + ", reference count " + second.size());
            return;
        }
        for (int i = 0; i < first.size(); i++) {
            if (!first.get(i).equals(second.get(i))) {
                differences.add(
                        name
                                + ": first difference at canonical index "
                                + i
                                + " (primary "
                                + first.get(i)
                                + ", reference "
                                + second.get(i)
                                + ")");
                return;
            }
        }
    }

    private static final class CanonicalMesh {
        private final List<List<Double>> points = new ArrayList<>();
        private final List<List<Number>> triangles = new ArrayList<>();
        private final List<List<Integer>> segments = new ArrayList<>();
        private final List<List<Integer>> neighbors = new ArrayList<>();

        private CanonicalMesh(TriangleMesherOutput mesh) {
            Integer[] pointOrder = indices(mesh.numberOfPoints);
            Arrays.sort(
                    pointOrder,
                    Comparator.comparingDouble((Integer i) -> coordinate(mesh.pointList[2 * i]))
                            .thenComparingDouble(i -> coordinate(mesh.pointList[2 * i + 1])));
            int[] pointIds = new int[mesh.numberOfPoints];
            for (int i = 0; i < pointOrder.length; i++) {
                int original = pointOrder[i];
                pointIds[original] = i;
                points.add(
                        Arrays.asList(
                                coordinate(mesh.pointList[2 * original]),
                                coordinate(mesh.pointList[2 * original + 1])));
            }

            int[][] corners = new int[mesh.numberOfTriangles][3];
            for (int i = 0; i < corners.length; i++) {
                for (int j = 0; j < 3; j++) {
                    corners[i][j] = pointIds[mesh.triangleList[3 * i + j]];
                }
                Arrays.sort(corners[i]);
            }
            Integer[] triangleOrder = indices(mesh.numberOfTriangles);
            Arrays.sort(triangleOrder, (a, b) -> compareIndices(corners[a], corners[b]));
            int[] triangleIds = new int[mesh.numberOfTriangles];
            for (int i = 0; i < triangleOrder.length; i++) {
                int original = triangleOrder[i];
                triangleIds[original] = i;
                int[] vertices = corners[original];
                double attribute = mesh.triangleAttributeList == null ? 0 : mesh.triangleAttributeList[original];
                triangles.add(Arrays.asList(vertices[0], vertices[1], vertices[2], coordinate(attribute)));
            }
            for (int original : triangleOrder) {
                Integer[] cornerOrder = {0, 1, 2};
                Arrays.sort(cornerOrder, Comparator.comparingInt(j -> pointIds[mesh.triangleList[3 * original + j]]));
                List<Integer> adjacency = new ArrayList<>(3);
                for (int j : cornerOrder) {
                    int neighbor = mesh.neighborList[3 * original + j];
                    adjacency.add(neighbor < 0 ? -1 : triangleIds[neighbor]);
                }
                neighbors.add(adjacency);
            }
            int[] segmentList = mesh.segmentList;
            for (int i = 0; segmentList != null && i < mesh.numberOfSegments; i++) {
                int a = pointIds[segmentList[2 * i]];
                int b = pointIds[segmentList[2 * i + 1]];
                int marker = mesh.segmentMarkerList == null ? 0 : mesh.segmentMarkerList[i];
                segments.add(Arrays.asList(Math.min(a, b), Math.max(a, b), marker));
            }
            segments.sort((a, b) -> {
                for (int i = 0; i < 3; i++) {
                    int order = Integer.compare(a.get(i), b.get(i));
                    if (order != 0) {
                        return order;
                    }
                }
                return 0;
            });
        }
    }

    private static Integer[] indices(int count) {
        Integer[] result = new Integer[count];
        for (int i = 0; i < count; i++) {
            result[i] = i;
        }
        return result;
    }

    private static double coordinate(double value) {
        return value == 0.0 ? 0.0 : value;
    }

    private static int compareIndices(int[] first, int[] second) {
        for (int i = 0; i < first.length; i++) {
            int order = Integer.compare(first[i], second[i]);
            if (order != 0) {
                return order;
            }
        }
        return 0;
    }
}
