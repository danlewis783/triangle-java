package com.example.placeholder.triangle;

import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Input to {@link TriangleMesher}: a planar straight-line graph plus options.
 * <p>
 * Plain-data fields (interleaved primitive arrays) so this type is both the natural Java model and a clean
 * marshalling boundary for the JNA adapter. Coordinate arrays are interleaved {@code x0,y0,x1,y1,...}; index arrays
 * are zero-based into the point list.
 * <p>
 * Prefer {@link #builder()} over populating the fields by hand: the builder derives every count from what was added,
 * so the count/array mismatches the input contract rejects cannot be constructed.
 */
@SuppressWarnings("NotNullFieldNotInitialized") // IntelliJ; mutable bag: the caller populates the fields
public final class TriangleMesherInput {

    /** Point coordinates, interleaved: {@code x0,y0,x1,y1,...} (length 2*N). */
    public double[] pointList;

    /** Segment endpoints, interleaved point indices; null if none. */
    public int @Nullable [] segmentList;

    /** One marker per segment (opaque integer tag); null if none. */
    public int @Nullable [] segmentMarkerList;

    /** One point per hole, interleaved {@code x0,y0,...}; null if none. */
    public double @Nullable [] holeList;

    /** Per region: {@code x, y, attribute, maxArea} repeating (length 4*R); null if none. */
    public double @Nullable [] regionList;

    public int numberOfPoints;
    public int numberOfSegments;
    public int numberOfHoles;
    public int numberOfRegions;

    /** Minimum interior angle (degrees) for quality meshing; {@code <= 0} = off. */
    public double minAngleDegrees;

    /** Suppress diagnostic output. */
    public boolean quiet;

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent construction of a {@link TriangleMesherInput} without hand-packing parallel arrays: {@link #point} returns
     * the new point's index for wiring segments, and {@link #build} derives all counts. Quiet mode defaults to on (a
     * library should not print).
     * <pre>{@code
     * TriangleMesherInput.Builder b = TriangleMesherInput.builder();
     * int a = b.point(0, 0);
     * int c = b.point(1, 0);
     * int d = b.point(1, 1);
     * TriangleMesherInput in = b.segment(a, c, 1).segment(c, d, 1).segment(d, a, 1)
     *         .minAngleDegrees(20)
     *         .build();
     * }</pre>
     */
    public static final class Builder {

        /* Growable arrays, each filled to its count of entries (not of items). */
        private double[] points = new double[16];
        private int pointsLength;
        private int[] segments = new int[16];
        private int segmentsLength;
        private int[] segmentMarkers = new int[8];
        private int segmentMarkersLength;
        private double[] holes = new double[0];
        private int holesLength;
        private double[] regions = new double[0];
        private int regionsLength;
        private double minAngleDegrees;
        private boolean quiet = true;

        private Builder() {}

        /** {@code a}, or a copy of it at least twice as long when it holds fewer than {@code needed} entries. */
        private static double[] ensure(double[] a, int needed) {
            return needed <= a.length ? a : Arrays.copyOf(a, Math.max(needed, 2 * a.length));
        }

        private static int[] ensure(int[] a, int needed) {
            return needed <= a.length ? a : Arrays.copyOf(a, Math.max(needed, 2 * a.length));
        }

        /** Add a point; returns its index, for wiring segments. */
        public int point(double x, double y) {
            points = ensure(points, pointsLength + 2);
            points[pointsLength++] = x;
            points[pointsLength++] = y;
            return pointsLength / 2 - 1;
        }

        /** Add an unmarked segment (marker 0) between point indices {@code a} and {@code b}. */
        public Builder segment(int a, int b) {
            return segment(a, b, 0);
        }

        /** Add a segment between point indices {@code a} and {@code b} carrying {@code marker}. */
        public Builder segment(int a, int b, int marker) {
            segments = ensure(segments, segmentsLength + 2);
            segments[segmentsLength++] = a;
            segments[segmentsLength++] = b;
            segmentMarkers = ensure(segmentMarkers, segmentMarkersLength + 1);
            segmentMarkers[segmentMarkersLength++] = marker;
            return this;
        }

        /** Mark the region containing {@code (x, y)} as a hole to carve away. */
        public Builder hole(double x, double y) {
            holes = ensure(holes, holesLength + 2);
            holes[holesLength++] = x;
            holes[holesLength++] = y;
            return this;
        }

        /**
         * Seed the region containing {@code (x, y)} with {@code attribute} and, when {@code maxArea > 0}, a per-region
         * maximum triangle area.
         */
        public Builder region(double x, double y, double attribute, double maxArea) {
            regions = ensure(regions, regionsLength + 4);
            regions[regionsLength++] = x;
            regions[regionsLength++] = y;
            regions[regionsLength++] = attribute;
            regions[regionsLength++] = maxArea;
            return this;
        }

        /** Minimum interior angle in degrees for quality meshing; {@code <= 0} = off. */
        public Builder minAngleDegrees(double degrees) {
            this.minAngleDegrees = degrees;
            return this;
        }

        /** Diagnostic output suppression; the builder defaults to quiet. */
        public Builder quiet(boolean quiet) {
            this.quiet = quiet;
            return this;
        }

        public TriangleMesherInput build() {
            TriangleMesherInput in = new TriangleMesherInput();
            in.pointList = Arrays.copyOf(points, pointsLength);
            in.numberOfPoints = pointsLength / 2;
            in.numberOfSegments = segmentMarkersLength;
            if (in.numberOfSegments > 0) {
                in.segmentList = Arrays.copyOf(segments, segmentsLength);
                in.segmentMarkerList = Arrays.copyOf(segmentMarkers, segmentMarkersLength);
            }
            in.numberOfHoles = holesLength / 2;
            if (in.numberOfHoles > 0) {
                in.holeList = Arrays.copyOf(holes, holesLength);
            }
            in.numberOfRegions = regionsLength / 4;
            if (in.numberOfRegions > 0) {
                in.regionList = Arrays.copyOf(regions, regionsLength);
            }
            in.minAngleDegrees = minAngleDegrees;
            in.quiet = quiet;
            return in;
        }
    }
}
