package com.example.placeholder.triangle.impl.java;

/**
 * An input or a state that the triangulation cannot go on from, reported where the C original printed a message and
 * ended the process.
 * <p>
 * {@link #code()} is the status that native Triangle's {@code triangulate()} returns for the same input, so the two
 * can be compared; {@link #getMessage()} matches native Triangle's {@code tristrerror()} where it can.
 */
public final class TriangleException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** The {@code a} switch was followed by a number that is not greater than zero. */
    public static final int MAX_AREA_NOT_POSITIVE = 1;

    /** Fewer than three input vertices. */
    public static final int TOO_FEW_VERTICES = 2;

    /** An input array is missing or has a length that contradicts a count. */
    public static final int INVALID_INPUT = 3;

    /** An input vertex coordinate is NaN or infinite. */
    public static final int NON_FINITE_COORDINATE = 4;

    /** Refinement would have to create an edge shorter than double precision allows. */
    public static final int PRECISION_EXHAUSTED = 5;

    /** The mesh reached a state the algorithm considers impossible. */
    public static final int INTERNAL = 6;

    /** An output array could not be allocated. */
    public static final int OUT_OF_MEMORY = 7;

    /** Every input vertex is at the same location. */
    public static final int IDENTICAL_VERTICES = 8;

    /** Quality refinement met a triangle with an edge whose squared length is zero or infinite. */
    public static final int DEGENERATE_EDGE = 9;

    private final int code;

    private TriangleException(int code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * The status code native Triangle returns for the same failure.
     *
     * @return the code, one of the constants of this class
     */
    public int code() {
        return code;
    }

    static TriangleException maxAreaNotPositive() {
        return new TriangleException(MAX_AREA_NOT_POSITIVE, "maximum area must be greater than zero");
    }

    static TriangleException tooFewVertices() {
        return new TriangleException(TOO_FEW_VERTICES, "input must have at least three input vertices");
    }

    static TriangleException identicalVertices() {
        return new TriangleException(IDENTICAL_VERTICES, "all input vertices are at the same location");
    }

    static TriangleException invalidInput(String what) {
        return new TriangleException(INVALID_INPUT, "invalid input: " + what);
    }

    static TriangleException nonFiniteCoordinate() {
        return new TriangleException(NON_FINITE_COORDINATE, "input contains a NaN or infinite coordinate");
    }

    static TriangleException precisionExhausted(double x, double y) {
        return new TriangleException(
                PRECISION_EXHAUSTED,
                "ran out of precision at (" + x + ", " + y + "): the mesh cannot be refined further with"
                        + " double-precision arithmetic; try a larger minimum angle or maximum area");
    }

    static TriangleException internal(String what) {
        return new TriangleException(INTERNAL, "internal error: " + what);
    }

    static TriangleException outOfMemory() {
        return new TriangleException(OUT_OF_MEMORY, "out of memory");
    }

    static TriangleException degenerateEdge() {
        return new TriangleException(
                DEGENERATE_EDGE,
                "quality refinement met a triangle edge of zero or infinite length: two mesh vertices coincide,"
                        + " as when several segments cross at almost the same point");
    }
}
