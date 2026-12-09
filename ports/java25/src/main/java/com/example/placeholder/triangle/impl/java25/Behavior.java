package com.example.placeholder.triangle.impl.java25;

/**
 * The switches that control one triangulation ({@code struct behavior} and {@code parsecommandline()} in C).
 * <p>
 * Component names follow the C {@code struct behavior}.
 *
 * @param poly {@code p}: triangulate a planar straight line graph
 * @param quality {@code q} or {@code a}: quality mesh generation
 * @param vararea {@code a} without a number: per-region area constraints
 * @param fixedarea {@code a} with a number: one global area constraint, in {@code maxarea}
 * @param regionattrib {@code A}: assign a regional attribute to each triangle
 * @param convex {@code c}: enclose the convex hull with segments
 * @param jettison {@code j}: jettison unused vertices from the output
 * @param firstnumber 0 with the {@code z} switch, otherwise 1; all items are numbered from here
 * @param edgesout {@code e}: output a list of edges
 * @param neighbors {@code n}: output a list of triangle neighbors
 * @param nobound {@code B}: no boundary markers in the output
 * @param nopolywritten {@code P}: no output segments
 * @param nonodewritten {@code N}: no output vertices
 * @param noelewritten {@code E}: no output triangles
 * @param noholes {@code O}: ignore holes
 * @param noexact {@code X}: no exact arithmetic
 * @param dwyer cleared by {@code l}: use only vertical cuts in divide-and-conquer
 * @param quiet {@code Q}: no terminal output
 * @param usesegments {@code p}, {@code q}, {@code a}, or {@code c}: segments are used at all
 * @param nobisect count of {@code Y} switches: prohibit Steiner points on segments
 * @param steiner number after {@code S}: maximum number of Steiner points, or -1 for no limit
 * @param minangle number after {@code q}: minimum angle in degrees
 * @param goodangle cosine squared of {@code minangle}
 * @param offconstant constant used to place off-center Steiner points
 * @param maxarea number after {@code a}: maximum triangle area, or -1 for none
 * @param threads number after {@code T}: the most threads to use, or 0 for as many as the machine has processors; the
 *     result does not depend on it, and the switch is not in the original
 */
record Behavior(
        boolean poly,
        boolean quality,
        boolean vararea,
        boolean fixedarea,
        boolean regionattrib,
        boolean convex,
        boolean jettison,
        int firstnumber,
        boolean edgesout,
        boolean neighbors,
        boolean nobound,
        boolean nopolywritten,
        boolean nonodewritten,
        boolean noelewritten,
        boolean noholes,
        boolean noexact,
        boolean dwyer,
        boolean quiet,
        boolean usesegments,
        int nobisect,
        int steiner,
        double minangle,
        double goodangle,
        double offconstant,
        double maxarea,
        int threads) {

    /**
     * Parses a switch string such as {@code "pq30a0.05zQ"}. Characters that are not switches are ignored, as in the
     * original.
     *
     * @param switches the switches
     * @return the parsed switches
     * @throws TriangleException if {@code a} is followed by a number that is not greater than zero
     */
    static Behavior parse(String switches) {
        var poly = false;
        var quality = false;
        var vararea = false;
        var fixedarea = false;
        var regionattrib = false;
        var convex = false;
        var jettison = false;
        var firstnumber = 1;
        var edgesout = false;
        var neighbors = false;
        var nobound = false;
        var nopolywritten = false;
        var nonodewritten = false;
        var noelewritten = false;
        var noholes = false;
        var noexact = false;
        var dwyer = true;
        var quiet = false;
        var nobisect = 0;
        var steiner = -1;
        var minangle = 0.0;
        var maxarea = -1.0;
        var threads = 0;
        var n = switches.length();
        for (var j = 0; j < n; j++) {
            switch (switches.charAt(j)) {
                case 'p' -> poly = true;
                case 'q' -> {
                    quality = true;
                    if (isNumberChar(peek(switches, j))) {
                        var start = j + 1;
                        while (isNumberChar(peek(switches, j))) {
                            j++;
                        }
                        minangle = strtod(switches, start, j + 1);
                    } else {
                        minangle = 20.0;
                    }
                }
                case 'a' -> {
                    quality = true;
                    if (isNumberChar(peek(switches, j))) {
                        fixedarea = true;
                        var start = j + 1;
                        while (isNumberChar(peek(switches, j))) {
                            j++;
                        }
                        maxarea = strtod(switches, start, j + 1);
                        if (maxarea <= 0.0) {
                            throw TriangleException.maxAreaNotPositive();
                        }
                    } else {
                        vararea = true;
                    }
                }
                case 'A' -> regionattrib = true;
                case 'c' -> convex = true;
                case 'j' -> jettison = true;
                case 'z' -> firstnumber = 0;
                case 'e' -> edgesout = true;
                case 'n' -> neighbors = true;
                case 'B' -> nobound = true;
                case 'P' -> nopolywritten = true;
                case 'N' -> nonodewritten = true;
                case 'E' -> noelewritten = true;
                case 'O' -> noholes = true;
                case 'X' -> noexact = true;
                case 'Y' -> nobisect++;
                case 'S' -> {
                    steiner = 0;
                    while (isDigit(peek(switches, j))) {
                        j++;
                        steiner = steiner * 10 + (switches.charAt(j) - '0');
                    }
                }
                case 'T' -> {
                    threads = 0;
                    while (isDigit(peek(switches, j))) {
                        j++;
                        threads = (int) Math.min((long) threads * 10 + (switches.charAt(j) - '0'), Integer.MAX_VALUE);
                    }
                }
                case 'l' -> dwyer = false;
                case 'Q' -> quiet = true;
                default -> {}
            }
        }

        var usesegments = poly || quality || convex;
        /* StrictMath, so the result does not depend on the JIT. It gives MSVC's bits for 20 and 33 degrees; see
        BehaviorTest. */
        var cosine = StrictMath.cos(minangle * Math.PI / 180.0);
        var offconstant = cosine == 1.0 ? 0.0 : 0.475 * Math.sqrt((1.0 + cosine) / (1.0 - cosine));
        var goodangle = cosine * cosine;
        /* Area constraints and regional attributes need a PSLG to come from. */
        if (!poly) {
            vararea = false;
            regionattrib = false;
        }
        return new Behavior(
                poly, quality, vararea, fixedarea, regionattrib, convex, jettison, firstnumber, edgesout, neighbors,
                nobound, nopolywritten, nonodewritten, noelewritten, noholes, noexact, dwyer, quiet, usesegments,
                nobisect, steiner, minangle, goodangle, offconstant, maxarea, threads);
    }

    private static char peek(String s, int j) {
        return j + 1 < s.length() ? s.charAt(j + 1) : 0;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isNumberChar(char c) {
        return isDigit(c) || c == '.';
    }

    /**
     * {@code strtod()} restricted to the digits and periods the switch parser collects: the longest prefix of
     * {@code s[start, end)} of the form {@code digits[.digits]}, or 0.0 if there is none.
     */
    private static double strtod(String s, int start, int end) {
        int stop = start;
        boolean seenDigit = false;
        while (stop < end && isDigit(s.charAt(stop))) {
            stop++;
            seenDigit = true;
        }
        if (stop < end && s.charAt(stop) == '.') {
            int fracEnd = stop + 1;
            while (fracEnd < end && isDigit(s.charAt(fracEnd))) {
                fracEnd++;
                seenDigit = true;
            }
            if (seenDigit) {
                stop = fracEnd;
            }
        }
        if (!seenDigit) {
            return 0.0;
        }
        /* Digits with at most one period, which Double.parseDouble rounds correctly, as strtod does. */
        return Double.parseDouble(s.substring(start, stop));
    }
}
