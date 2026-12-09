package com.example.placeholder.triangle.impl.java;

/**
 * The switches that control one triangulation ({@code struct behavior} and {@code parsecommandline()} in C).
 * <p>
 * Field names follow the C {@code struct behavior}.
 */
final class Behavior {

    /** {@code p}: triangulate a planar straight line graph. */
    boolean poly;

    /** {@code q} or {@code a}: quality mesh generation. */
    boolean quality;

    /** {@code a} without a number: per-region area constraints. */
    boolean vararea;

    /** {@code a} with a number: one global area constraint, in {@link #maxarea}. */
    boolean fixedarea;

    /** {@code A}: assign a regional attribute to each triangle. */
    boolean regionattrib;

    /** {@code c}: enclose the convex hull with segments. */
    boolean convex;

    /** {@code j}: jettison unused vertices from the output. */
    boolean jettison;

    /** 0 with the {@code z} switch, otherwise 1. All items are numbered from here. */
    int firstnumber = 1;

    /** {@code e}: output a list of edges. */
    boolean edgesout;

    /** {@code n}: output a list of triangle neighbors. */
    boolean neighbors;

    /** {@code B}: no boundary markers in the output. */
    boolean nobound;

    /** {@code P}: no output segments. */
    boolean nopolywritten;

    /** {@code N}: no output vertices. */
    boolean nonodewritten;

    /** {@code E}: no output triangles. */
    boolean noelewritten;

    /** {@code O}: ignore holes. */
    boolean noholes;

    /** {@code X}: no exact arithmetic. */
    boolean noexact;

    /** Cleared by {@code l}: use only vertical cuts in divide-and-conquer. */
    boolean dwyer = true;

    /** {@code Q}: no terminal output. */
    boolean quiet;

    /** {@code p}, {@code q}, {@code a}, or {@code c}: segments are used at all. */
    boolean usesegments;

    /** Count of {@code Y} switches: prohibit Steiner points on segments. */
    int nobisect;

    /** Number after {@code S}: maximum number of Steiner points, or -1 for no limit. */
    int steiner = -1;

    /** Number after {@code q}: minimum angle in degrees. */
    double minangle;

    /** Cosine squared of {@link #minangle}. */
    double goodangle;

    /** Constant used to place off-center Steiner points. */
    double offconstant;

    /** Number after {@code a}: maximum triangle area. */
    double maxarea = -1.0;

    /**
     * Number after {@code T}: the most threads to use, or 0 for as many as the machine has processors. The result does
     * not depend on it. This switch is not in the original.
     */
    int threads;

    private Behavior() {}

    /**
     * Parses a switch string such as {@code "pq30a0.05zQ"}. Characters that are not switches are ignored, as in the
     * original.
     *
     * @param switches the switches
     * @return the parsed switches
     * @throws TriangleException if {@code a} is followed by a number that is not greater than zero
     */
    static Behavior parse(String switches) {
        Behavior b = new Behavior();
        int n = switches.length();
        int j = 0;
        while (j < n) {
            switch (switches.charAt(j)) {
                case 'p':
                    b.poly = true;
                    break;
                case 'q':
                    b.quality = true;
                    if (isNumberChar(peek(switches, j))) {
                        int start = j + 1;
                        while (isNumberChar(peek(switches, j))) {
                            j++;
                        }
                        b.minangle = strtod(switches, start, j + 1);
                    } else {
                        b.minangle = 20.0;
                    }
                    break;
                case 'a':
                    b.quality = true;
                    if (isNumberChar(peek(switches, j))) {
                        b.fixedarea = true;
                        int start = j + 1;
                        while (isNumberChar(peek(switches, j))) {
                            j++;
                        }
                        b.maxarea = strtod(switches, start, j + 1);
                        if (b.maxarea <= 0.0) {
                            throw TriangleException.maxAreaNotPositive();
                        }
                    } else {
                        b.vararea = true;
                    }
                    break;
                case 'A':
                    b.regionattrib = true;
                    break;
                case 'c':
                    b.convex = true;
                    break;
                case 'j':
                    b.jettison = true;
                    break;
                case 'z':
                    b.firstnumber = 0;
                    break;
                case 'e':
                    b.edgesout = true;
                    break;
                case 'n':
                    b.neighbors = true;
                    break;
                case 'B':
                    b.nobound = true;
                    break;
                case 'P':
                    b.nopolywritten = true;
                    break;
                case 'N':
                    b.nonodewritten = true;
                    break;
                case 'E':
                    b.noelewritten = true;
                    break;
                case 'O':
                    b.noholes = true;
                    break;
                case 'X':
                    b.noexact = true;
                    break;
                case 'Y':
                    b.nobisect++;
                    break;
                case 'S':
                    b.steiner = 0;
                    while (isDigit(peek(switches, j))) {
                        j++;
                        b.steiner = b.steiner * 10 + (switches.charAt(j) - '0');
                    }
                    break;
                case 'T':
                    b.threads = 0;
                    while (isDigit(peek(switches, j))) {
                        j++;
                        long threads = (long) b.threads * 10 + (switches.charAt(j) - '0');
                        b.threads = (int) Math.min(threads, Integer.MAX_VALUE);
                    }
                    break;
                case 'l':
                    b.dwyer = false;
                    break;
                case 'Q':
                    b.quiet = true;
                    break;
                default:
                    break;
            }
            j++;
        }

        b.usesegments = b.poly || b.quality || b.convex;
        /* StrictMath, so the result does not depend on the JIT. It gives MSVC's bits for 20 and 33 degrees; see
        BehaviorTest. */
        b.goodangle = StrictMath.cos(b.minangle * Math.PI / 180.0);
        b.offconstant = b.goodangle == 1.0 ? 0.0 : 0.475 * Math.sqrt((1.0 + b.goodangle) / (1.0 - b.goodangle));
        b.goodangle *= b.goodangle;
        /* Area constraints and regional attributes need a PSLG to come from. */
        if (!b.poly) {
            b.vararea = false;
            b.regionattrib = false;
        }
        return b;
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
