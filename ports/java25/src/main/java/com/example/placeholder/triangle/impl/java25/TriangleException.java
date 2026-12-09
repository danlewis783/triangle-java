package com.example.placeholder.triangle.impl.java25;

/**
 * An input or a state that the triangulation cannot go on from, reported where the C original printed a message and
 * ended the process.
 * <p>
 * {@link #status()} is the status that native Triangle's {@code triangulate()} returns for the same input, so the two
 * can be compared; {@link #getMessage()} matches native Triangle's {@code tristrerror()} where it can.
 */
public final class TriangleException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Why the triangulation failed, with the status code native Triangle returns for it. */
    public enum Status {

        /** The {@code a} switch was followed by a number that is not greater than zero. */
        MAX_AREA_NOT_POSITIVE(1),

        /** Fewer than three input vertices. */
        TOO_FEW_VERTICES(2),

        /** An input array is missing or has a length that contradicts a count. */
        INVALID_INPUT(3),

        /** An input vertex coordinate is NaN or infinite. */
        NON_FINITE_COORDINATE(4),

        /** Refinement would have to create an edge shorter than double precision allows. */
        PRECISION_EXHAUSTED(5),

        /** The mesh reached a state the algorithm considers impossible. */
        INTERNAL(6),

        /** An output array could not be allocated. */
        OUT_OF_MEMORY(7),

        /** Every input vertex is at the same location. */
        IDENTICAL_VERTICES(8),

        /** Quality refinement met a triangle with an edge whose squared length is zero or infinite. */
        DEGENERATE_EDGE(9);

        private final int code;

        Status(int code) {
            this.code = code;
        }

        /**
         * The status code native Triangle returns.
         *
         * @return the code
         */
        public int code() {
            return code;
        }
    }

    private final Status status;

    private TriangleException(Status status, String message) {
        super(message);
        this.status = status;
    }

    /**
     * Why the triangulation failed.
     *
     * @return the status
     */
    public Status status() {
        return status;
    }

    /**
     * The status code native Triangle returns for the same failure.
     *
     * @return the code of {@link #status()}
     */
    public int code() {
        return status.code();
    }

    static TriangleException maxAreaNotPositive() {
        return new TriangleException(Status.MAX_AREA_NOT_POSITIVE, "maximum area must be greater than zero");
    }

    static TriangleException tooFewVertices() {
        return new TriangleException(Status.TOO_FEW_VERTICES, "input must have at least three input vertices");
    }

    static TriangleException identicalVertices() {
        return new TriangleException(Status.IDENTICAL_VERTICES, "all input vertices are at the same location");
    }

    static TriangleException invalidInput(String what) {
        return new TriangleException(Status.INVALID_INPUT, "invalid input: " + what);
    }

    static TriangleException nonFiniteCoordinate() {
        return new TriangleException(Status.NON_FINITE_COORDINATE, "input contains a NaN or infinite coordinate");
    }

    static TriangleException precisionExhausted(double x, double y) {
        return new TriangleException(
                Status.PRECISION_EXHAUSTED,
                "ran out of precision at (%s, %s): the mesh cannot be refined further with double-precision"
                        .formatted(x, y)
                        + " arithmetic; try a larger minimum angle or maximum area");
    }

    static TriangleException internal(String what) {
        return new TriangleException(Status.INTERNAL, "internal error: " + what);
    }

    static TriangleException outOfMemory() {
        return new TriangleException(Status.OUT_OF_MEMORY, "out of memory");
    }

    static TriangleException degenerateEdge() {
        return new TriangleException(
                Status.DEGENERATE_EDGE,
                """
                quality refinement met a triangle edge of zero or infinite length: two mesh vertices coincide, \
                as when several segments cross at almost the same point""");
    }
}
