package com.example.placeholder.triangle.impl.java;

/** Circumcenters and off-centers (circumcenter.rs of the Rust port). */
final class Circumcenter {

    private Circumcenter() {}

    /**
     * Find the circumcenter of a triangle, or, if {@code offcenter} is set and it is closer to the shortest edge, Alper
     * Ungor's off-center.
     * <p>
     * The point at which to split the triangle is written in two coordinate systems: x-y coordinates to
     * {@code result[0]} and {@code result[1]}, and barycentric coordinates to {@code result[2]} (xi) and
     * {@code result[3]} (eta). In the latter the triangle's origin is the origin of the coordinate system, its
     * destination is one unit along the xi axis, and its apex is one unit along the eta axis.
     *
     * @param b the switches
     * @param torgx the x coordinate of the triangle's origin
     * @param torgy the y coordinate of the triangle's origin
     * @param tdestx the x coordinate of the triangle's destination
     * @param tdesty the y coordinate of the triangle's destination
     * @param tapexx the x coordinate of the triangle's apex
     * @param tapexy the y coordinate of the triangle's apex
     * @param offcenter whether an off-center may be chosen instead of the circumcenter
     * @param result receives x, y, xi, and eta; at least four long
     */
    static void findcircumcenter(
            Behavior b,
            double torgx, double torgy, double tdestx, double tdesty, double tapexx, double tapexy,
            boolean offcenter, double[] result) {
        // Compute the circumcenter of the triangle.
        double xdo = tdestx - torgx;
        double ydo = tdesty - torgy;
        double xao = tapexx - torgx;
        double yao = tapexy - torgy;
        double dodist = xdo * xdo + ydo * ydo;
        double aodist = xao * xao + yao * yao;
        double dadist = (tdestx - tapexx) * (tdestx - tapexx) + (tdesty - tapexy) * (tdesty - tapexy);
        double denominator;
        if (b.noexact) {
            denominator = 0.5 / (xdo * yao - xao * ydo);
        } else {
            // Use the counterclockwise() routine to ensure a positive (and reasonably accurate) result, avoiding any
            // possibility of division by zero.
            denominator = 0.5 / Predicates.counterclockwise(b, tdestx, tdesty, tapexx, tapexy, torgx, torgy);
        }
        double dx = (yao * dodist - ydo * aodist) * denominator;
        double dy = (xdo * aodist - xao * dodist) * denominator;

        // Find the (squared) length of the triangle's shortest edge. This serves as a conservative estimate of the
        // insertion radius of the circumcenter's parent. The estimate is used to ensure that the algorithm terminates
        // even if very small angles appear in the input PSLG.
        boolean useoffcenter = offcenter && b.offconstant > 0.0;
        if (dodist < aodist && dodist < dadist) {
            if (useoffcenter) {
                // Find the position of the off-center, as described by Alper Ungor.
                double dxoff = 0.5 * xdo - b.offconstant * ydo;
                double dyoff = 0.5 * ydo + b.offconstant * xdo;
                // If the off-center is closer to the origin than the circumcenter, use the off-center instead.
                if (dxoff * dxoff + dyoff * dyoff < dx * dx + dy * dy) {
                    dx = dxoff;
                    dy = dyoff;
                }
            }
        } else if (aodist < dadist) {
            if (useoffcenter) {
                double dxoff = 0.5 * xao + b.offconstant * yao;
                double dyoff = 0.5 * yao - b.offconstant * xao;
                // If the off-center is closer to the origin than the circumcenter, use the off-center instead.
                if (dxoff * dxoff + dyoff * dyoff < dx * dx + dy * dy) {
                    dx = dxoff;
                    dy = dyoff;
                }
            }
        } else if (useoffcenter) {
            double dxoff = 0.5 * (tapexx - tdestx) - b.offconstant * (tapexy - tdesty);
            double dyoff = 0.5 * (tapexy - tdesty) + b.offconstant * (tapexx - tdestx);
            // If the off-center is closer to the destination than the circumcenter, use the off-center instead.
            if (dxoff * dxoff + dyoff * dyoff < (dx - xdo) * (dx - xdo) + (dy - ydo) * (dy - ydo)) {
                dx = xdo + dxoff;
                dy = ydo + dyoff;
            }
        }

        result[0] = torgx + dx;
        result[1] = torgy + dy;
        // To interpolate vertex attributes for the new vertex inserted at the circumcenter, define a coordinate system
        // with a xi-axis, directed from the triangle's origin to its destination, and an eta-axis, directed from its
        // origin to its apex.
        result[2] = (yao * dx - xao * dy) * (2.0 * denominator);
        result[3] = (xdo * dy - ydo * dx) * (2.0 * denominator);
    }
}
