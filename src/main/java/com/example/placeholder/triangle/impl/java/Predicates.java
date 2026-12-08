package com.example.placeholder.triangle.impl.java;

/** The robust geometric predicates and their exact arithmetic (predicates.rs of the Rust port). */
final class Predicates {

    private Predicates() {}

    /** Positive if pa, pb, pc occur in counterclockwise order, negative if clockwise, zero if collinear. */
    static double counterclockwise(Behavior b, double pax, double pay, double pbx, double pby, double pcx, double pcy) {
        throw new UnsupportedOperationException("not ported yet");
    }

    /** Positive if pd lies inside the circle through pa, pb, pc (counterclockwise), negative outside, zero on it. */
    static double incircle(
            Behavior b,
            double pax, double pay, double pbx, double pby, double pcx, double pcy, double pdx, double pdy) {
        throw new UnsupportedOperationException("not ported yet");
    }
}