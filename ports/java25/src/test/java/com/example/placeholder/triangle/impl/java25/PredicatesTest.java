package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Tests {@link Predicates}: the tests of predicates.rs, plus the values the Rust port returns.
 * <p>
 * Triangle uses the value of a determinant, not only its sign, so the values are checked bit for bit against the Rust
 * port, which matches native Triangle. They were produced by compiling the Rust predicates.rs, unchanged, into a
 * small program that evaluated the contract cases and the sweep of {@link #sweepMatchesRust}.
 */
class PredicatesTest {

    private static final String ORACLE = "/contract/predicates.txt";

    /** The bits of the Rust port's value for each case of {@link #ORACLE}, in order. */
    private static final long[] ORACLE_VALUES = {
            0x3ff0000000000000L, 0xbff0000000000000L, 0x0000000000000000L, 0x8000000000000000L,
            0x4064200000000000L, 0x0000000000000000L, 0x3e90000000000000L, 0xbe90000000000000L,
            0x3df0000000000000L, 0xbdf0000000000000L, 0x3d50000000000000L, 0xbd50000000000000L,
            0x3cd0000000000000L, 0xbcd0000000000000L, 0x3c90000000000000L, 0xbc90000000000000L,
            0x3c80000000000000L, 0xbc80000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x3c98000000000000L, 0xbc92000000000000L, 0x3cbe000000000000L, 0xbcbf800000000000L,
            0x3dd12e0c00000000L, 0xbdd12e0c00000000L, 0x3d516a8000000000L, 0xbd516a8000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x3eb0000000000000L,
            0xbeb0000000000000L, 0x3e10000000000000L, 0xbe10000000000000L, 0x3d70000000000000L,
            0xbd70000000000000L, 0x3cf0000000000000L, 0xbcf0000000000000L, 0x3cb0000000000000L,
            0xbcb0000000000000L, 0x3ca0000000000000L, 0xbca0000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x3cb8000000000000L, 0xbcb2000000000000L, 0x3cde000000000000L,
            0xbcdf800000000000L, 0x3df12e0c00000000L, 0xbdf12e0c00000000L, 0x3d716a8000000000L,
            0xbd716a8000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x3f83880000000000L, 0xbf83880000000000L, 0x3ee3880000000000L, 0xbee3880000000000L,
            0x3e43880000000000L, 0xbe43880000000000L, 0x3dc3800000000000L, 0xbdc3800000000000L,
            0x3d80000000000000L, 0xbd80000000000000L, 0x3d80000000000000L, 0xbd80000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x3d88000000000000L, 0xbd88000000000000L,
            0x3db3000000000000L, 0xbdb3000000000000L, 0x3ec4f8b580000000L, 0xbec4f8b580000000L,
            0x3e45428000000000L, 0xbe45428000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x412d1a94a2000000L, 0xc12d1a94a2000000L, 0x408d1a94a0000000L,
            0xc08d1a94a0000000L, 0x3fed1a8000000000L, 0xbfed1a8000000000L, 0x3f6d000000000000L,
            0xbf6d000000000000L, 0x3f30000000000000L, 0xbf30000000000000L, 0x3f1e848000000000L,
            0xbf1e848000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x3f34000000000000L,
            0xbf34000000000000L, 0x3f5c000000000000L, 0xbf5c000000000000L, 0x406f400000000000L,
            0xc06f400000000000L, 0x3fefae0000000000L, 0xbfefae0000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x3c31979981300000L, 0xbc31979981300000L,
            0x3b91979980000000L, 0xbb91979980000000L, 0x3af197c000000000L, 0xbaf197c000000000L,
            0x3a71c00000000000L, 0xba71c00000000000L, 0x3a30000000000000L, 0xba30000000000000L,
            0x3a20c6f7a0b5ed8dL, 0xba20c6f7a0b5ed8dL, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x3a38000000000000L, 0xba38000000000000L, 0x3a60800000000000L, 0xba60800000000000L,
            0x3b72e3b3c0000000L, 0xbb72e3b3c0000000L, 0x3af3264000000000L, 0xbaf3264000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x4000000000000000L, 0xc02c000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0xbe90000080000000L, 0x3e8fffff00000000L,
            0xbdf0000000000000L, 0x3df0000000000000L, 0xbd50000000000000L, 0x3d50000000000000L,
            0xbcd0000000000008L, 0x3ccffffffffffff0L, 0xbc90000000000001L, 0x3c8fffffffffffffL,
            0x0000000000000000L, 0x3c7fffffffffffffL, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0xbc90000000000001L, 0x3c97fffffffffffeL, 0xbcc0000000000004L, 0x3cbffffffffffff7L,
            0xbdd12e0c00000000L, 0x3dd12e0c00000000L, 0xbd516c0000000000L, 0x3d516a0000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0xbed0000080000000L,
            0x3ecfffff00000000L, 0xbe30000000000000L, 0x3e30000000000000L, 0xbd90000000000000L,
            0x3d90000000000000L, 0xbd10000000000008L, 0x3d0ffffffffffff0L, 0xbcd0000000000001L,
            0x3ccfffffffffffffL, 0x0000000000000000L, 0x3cbfffffffffffffL, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0xbcd0000000000001L, 0x3cd7fffffffffffeL, 0xbd00000000000004L,
            0x3cfffffffffffff7L, 0xbe112e0c00000000L, 0x3e112e0c00000000L, 0xbd916c0000000000L,
            0x3d916a0000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0xc077d784bea00000L, 0x4077d78341600000L, 0xbfd7d78400000000L, 0x3fd7d78400000000L,
            0xbf37d80000000000L, 0x3f37d80000000000L, 0xbeb6e3600000000aL, 0x3eb6e35ffffffff6L,
            0xbe7e848000000001L, 0x3e7e847fffffffffL, 0xbe6e848000000002L, 0x3e6e847ffffffffeL,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0xbe7e848000000001L, 0x3e7e847fffffffffL,
            0xbea6e36000000006L, 0x3ea6e35ffffffffaL, 0xbfb9999e00000000L, 0x3fb9999e00000000L,
            0xbf39f60000000000L, 0x3f39f60000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0xc3ca78444da00000L, 0x43ca7842a6200000L, 0xc32a784480000000L,
            0x432a784480000000L, 0xc28a780000000000L, 0x428a780000000000L, 0xc20bc16d674ec80fL,
            0x420bc16d674ec7f1L, 0xc1cbc16d674ec801L, 0x41cbc16d674ec7ffL, 0xc1bbc16d674ec801L,
            0x41bbc16d674ec7ffL, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0xc1d4d1120d7b1600L,
            0x41d4d1120d7b1600L, 0xc1fbc16d674ec808L, 0x41fbc16d674ec7f8L, 0xc30c6bf400000000L,
            0x430c6bf400000000L, 0xc28cd00000000000L, 0x428cd00000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0xb9d357c334600000L, 0x39d357c1fee00000L,
            0xb93357c200000000L, 0x393357c300000000L, 0xb893560000000000L, 0x3893560000000000L,
            0xb814c0a98c0c8c2dL, 0x3814c0a98c0c8c14L, 0xb7d2725dd1d243acL, 0x37d2725dd1d243aaL,
            0xb7d2725dd1d243acL, 0x37d2725dd1d243aaL, 0x0000000000000000L, 0x0000000000000000L,
            0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L, 0x0000000000000000L,
            0xb7d2725dd1d243acL, 0x37d2725dd1d243aaL, 0xb802725dd1d243afL, 0x3802725dd1d243a7L,
            0xb914c4e800000000L, 0x3914c4ea00000000L, 0xb8950e0000000000L, 0x3895080000000000L,
            0x0000000000000000L, 0x0000000000000000L
    };

    /** The cases in the sweep, each giving two calls of each predicate. */
    private static final int SWEEP_COUNT = 200_000;

    /** The Rust port's hash of the counterclockwise values of the sweep. */
    private static final long SWEEP_CCW_HASH = 0xa09ad19b1fb8b5b8L;

    /** The Rust port's hash of the incircle values of the sweep. */
    private static final long SWEEP_INCIRCLE_HASH = 0x7789cb9de0308a7fL;

    /** The original {@code exactinit()} loop yields exactly the constants. */
    @Test
    void exactinit() {
        double half = 0.5;
        boolean everyOther = true;
        double epsilon = 1.0;
        double splitter = 1.0;
        double check = 1.0;
        double lastcheck;
        /* Repeatedly divide epsilon by two until it is too small to add to one without causing roundoff. (Also check
        if the sum is equal to the previous sum, for machines that round up instead of using exact rounding.) */
        do {
            lastcheck = check;
            epsilon *= half;
            if (everyOther) {
                splitter *= 2.0;
            }
            everyOther = !everyOther;
            check = 1.0 + epsilon;
        } while ((check != 1.0) && (check != lastcheck));
        splitter += 1.0;

        assertThat(bits(epsilon)).isEqualTo(bits(Predicates.EPSILON));
        assertThat(bits(splitter)).isEqualTo(bits(Predicates.SPLITTER));
        assertThat(bits((3.0 + 8.0 * epsilon) * epsilon)).isEqualTo(bits(Predicates.RESULTERRBOUND));
        assertThat(bits((3.0 + 16.0 * epsilon) * epsilon)).isEqualTo(bits(Predicates.CCWERRBOUNDA));
        assertThat(bits((2.0 + 12.0 * epsilon) * epsilon)).isEqualTo(bits(Predicates.CCWERRBOUNDB));
        assertThat(bits((9.0 + 64.0 * epsilon) * epsilon * epsilon)).isEqualTo(bits(Predicates.CCWERRBOUNDC));
        assertThat(bits((10.0 + 96.0 * epsilon) * epsilon)).isEqualTo(bits(Predicates.ICCERRBOUNDA));
        assertThat(bits((4.0 + 48.0 * epsilon) * epsilon)).isEqualTo(bits(Predicates.ICCERRBOUNDB));
        assertThat(bits((44.0 + 576.0 * epsilon) * epsilon * epsilon)).isEqualTo(bits(Predicates.ICCERRBOUNDC));
    }

    /** The constants have the bits of the C constants for IEEE double precision. */
    @Test
    void constantsHaveExactBits() {
        assertThat(bits(Predicates.EPSILON)).isEqualTo(bits(0x1.0p-53));
        assertThat(bits(Predicates.SPLITTER)).isEqualTo(bits(0x1.0000002p+27));
        assertThat(bits(Predicates.RESULTERRBOUND)).isEqualTo(bits(0x1.8000000000002p-52));
        assertThat(bits(Predicates.CCWERRBOUNDA)).isEqualTo(bits(0x1.8000000000004p-52));
        assertThat(bits(Predicates.CCWERRBOUNDB)).isEqualTo(bits(0x1.0000000000003p-52));
        assertThat(bits(Predicates.CCWERRBOUNDC)).isEqualTo(bits(0x1.2000000000004p-103));
        assertThat(bits(Predicates.ICCERRBOUNDA)).isEqualTo(bits(0x1.4000000000006p-50));
        assertThat(bits(Predicates.ICCERRBOUNDB)).isEqualTo(bits(0x1.0000000000006p-51));
        assertThat(bits(Predicates.ICCERRBOUNDC)).isEqualTo(bits(0x1.6000000000009p-101));
    }

    /** Signs of the exact predicates match those computed by the C library. */
    @Test
    void goldenSigns() {
        Behavior b = Behavior.parse("");
        int count = 0;
        for (String line : readOracle()) {
            String[] fields = fields(line);
            if (fields.length == 0) {
                continue;
            }
            int expected = Integer.parseInt(fields[fields.length - 1]);
            assertThat(sign(evaluate(b, fields))).as(line).isEqualTo(expected);
            count++;
        }
        assertThat(count).isPositive();
    }

    /** The values, not only the signs, are those of the Rust port, to the bit (the sign of a zero included). */
    @Test
    void goldenValuesMatchRust() {
        Behavior b = Behavior.parse("");
        int count = 0;
        for (String line : readOracle()) {
            String[] fields = fields(line);
            if (fields.length == 0) {
                continue;
            }
            assertThat(hex(evaluate(b, fields))).as(line).isEqualTo(hex(ORACLE_VALUES[count]));
            count++;
        }
        assertThat(count).isEqualTo(ORACLE_VALUES.length);
    }

    /** Near-degenerate inputs of many magnitudes, which reach every exact stage, give the Rust port's values. */
    @Test
    void sweepMatchesRust() {
        long[] hashes = sweep();
        assertThat(hex(hashes[0])).as("counterclockwise").isEqualTo(hex(SWEEP_CCW_HASH));
        assertThat(hex(hashes[1])).as("incircle").isEqualTo(hex(SWEEP_INCIRCLE_HASH));
    }

    /** Threads calling the predicates at once get the same values as one thread alone. */
    @Test
    void concurrentCallsAgree() throws Exception {
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<long[]>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(PredicatesTest::sweep));
            }
            for (Future<long[]> result : results) {
                long[] hashes = result.get();
                assertThat(hex(hashes[0])).as("counterclockwise").isEqualTo(hex(SWEEP_CCW_HASH));
                assertThat(hex(hashes[1])).as("incircle").isEqualTo(hex(SWEEP_INCIRCLE_HASH));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** The {@code X} switch returns the plain floating-point determinants. */
    @Test
    void noexactSkipsExactArithmetic() {
        Behavior x = Behavior.parse("X");
        double pax = 0.1;
        double pay = 0.1;
        double pbx = 0.3;
        double pby = 0.3;
        double pcx = 0.7;
        double pcy = 0.7;
        double ccw = (pax - pcx) * (pby - pcy) - (pay - pcy) * (pbx - pcx);
        assertThat(Predicates.counterclockwise(x, pax, pay, pbx, pby, pcx, pcy)).isEqualTo(ccw);

        double adx = 1.0 - 0.1;
        double ady = 0.0 - 0.2;
        double bdx = 0.0 - 0.1;
        double bdy = 1.0 - 0.2;
        double cdx = -1.0 - 0.1;
        double cdy = 0.0 - 0.2;
        double incircle = (adx * adx + ady * ady) * (bdx * cdy - cdx * bdy)
                + (bdx * bdx + bdy * bdy) * (cdx * ady - adx * cdy)
                + (cdx * cdx + cdy * cdy) * (adx * bdy - bdx * ady);
        assertThat(Predicates.incircle(x, 1.0, 0.0, 0.0, 1.0, -1.0, 0.0, 0.1, 0.2)).isEqualTo(incircle);
    }

    /**
     * Evaluates the sweep: nearly collinear and nearly cocircular points around several offsets and at several
     * scales, built with basic arithmetic only so that Rust computes the same inputs.
     *
     * @return the hashes of the counterclockwise and of the incircle values
     */
    private static long[] sweep() {
        Behavior b = Behavior.parse("");
        Rng rng = new Rng(0x5EED);
        long hccw = 0xCBF29CE484222325L;
        long hinc = 0xCBF29CE484222325L;
        double[] px = new double[4];
        double[] py = new double[4];
        for (int i = 0; i < SWEEP_COUNT; i++) {
            /* Nearly collinear. */
            double ox = rng.offset();
            double oy = rng.offset();
            double s = rng.scale();
            double ax = ox + s * rng.unit();
            double ay = oy + s * rng.unit();
            double bx = ox + s * rng.unit();
            double by = oy + s * rng.unit();
            double t = rng.unit();
            double cx = rng.nudge(ax + t * (bx - ax));
            double cy = rng.nudge(ay + t * (by - ay));
            hccw = mix(hccw, Predicates.counterclockwise(b, ax, ay, bx, by, cx, cy));
            hccw = mix(hccw, Predicates.counterclockwise(b, cx, cy, ax, ay, bx, by));

            /* Nearly cocircular, by the rational parametrization of the circle. */
            ox = rng.offset();
            oy = rng.offset();
            double r = rng.scale() * (0.5 + rng.unit());
            for (int q = 0; q < 4; q++) {
                double u = 2.0 * rng.unit() - 1.0;
                double d = 1.0 + u * u;
                px[q] = ox + r * ((1.0 - u * u) / d);
                py[q] = oy + r * ((2.0 * u) / d);
            }
            px[3] = rng.nudge(px[3]);
            py[3] = rng.nudge(py[3]);
            hinc = mix(hinc, Predicates.incircle(b, px[0], py[0], px[1], py[1], px[2], py[2], px[3], py[3]));
            hinc = mix(hinc, Predicates.incircle(b, px[3], py[3], px[0], py[0], px[1], py[1], px[2], py[2]));

            /* Exactly collinear (before the nudge), with inexact differences: the last exact stage. */
            int kind = rng.below(3);
            for (int q = 0; q < 3; q++) {
                px[q] = rng.magnitude();
                py[q] = kind == 0 ? px[q] : kind == 1 ? -px[q] : 2.0 * px[q];
            }
            nudgeOne(rng, px, py, 3);
            hccw = mix(hccw, Predicates.counterclockwise(b, px[0], py[0], px[1], py[1], px[2], py[2]));
            hccw = mix(hccw, Predicates.counterclockwise(b, px[1], py[1], px[0], py[0], px[2], py[2]));

            /* Exactly cocircular (before the nudge): a rectangle with inexact differences, for the last stages. */
            double x0 = rng.magnitude();
            double x1 = rng.magnitude();
            double y0 = rng.magnitude();
            double y1 = rng.magnitude();
            px[0] = x0;
            py[0] = y0;
            px[1] = x1;
            py[1] = y0;
            px[2] = x1;
            py[2] = y1;
            px[3] = x0;
            py[3] = y1;
            nudgeOne(rng, px, py, 4);
            int i0 = rng.below(4);
            int i1 = (i0 + 1) % 4;
            int i2 = (i0 + 2) % 4;
            int i3 = (i0 + 3) % 4;
            hinc = mix(hinc, Predicates.incircle(b, px[i0], py[i0], px[i1], py[i1], px[i2], py[i2], px[i3], py[i3]));
            hinc = mix(hinc, Predicates.incircle(b, px[i1], py[i1], px[i0], py[i0], px[i2], py[i2], px[i3], py[i3]));
        }
        return new long[] {hccw, hinc};
    }

    /** Nudges one coordinate of one of the first {@code n} points. */
    private static void nudgeOne(Rng rng, double[] px, double[] py, int n) {
        int k = rng.below(n);
        if (rng.below(2) == 0) {
            px[k] = rng.nudge(px[k]);
        } else {
            py[k] = rng.nudge(py[k]);
        }
    }

    private static long mix(long h, double v) {
        return (h ^ Double.doubleToRawLongBits(v)) * 0x00000100000001B3L;
    }

    /** SplitMix64, as in the Rust program that produced the expected hashes. */
    private static final class Rng {
        private static final double[] OFFSETS = {0.0, 1.0, 0.1, 1000.0, -12345.678, 1.0e6};
        private static final double[] SCALES = {1.0, 1.0e-3, 1.0e-6, 3.0, 1.0e3};
        private static final double[] MAGNITUDES = {1.0e-9, 1.0e-3, 1.0, 1.0e4, 1.0e9};

        private long state;

        Rng(long seed) {
            state = seed;
        }

        long next() {
            state += 0x9E3779B97F4A7C15L;
            long z = state;
            z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
            z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
            return z ^ (z >>> 31);
        }

        double unit() {
            return (next() >>> 11) * (1.0 / 9_007_199_254_740_992.0);
        }

        int below(int n) {
            return (int) Long.remainderUnsigned(next(), n);
        }

        double offset() {
            return OFFSETS[below(6)];
        }

        double scale() {
            return SCALES[below(5)];
        }

        /** A random sign times one of several magnitudes from 1e-9 to 1e9, times a number in [1, 2). */
        double magnitude() {
            double s = below(2) == 0 ? 1.0 : -1.0;
            double m = MAGNITUDES[below(5)];
            double u = unit();
            return s * m * (1.0 + u);
        }

        /** Moves {@code x} by -2 to 2 units in the last place, keeping it finite. */
        double nudge(double x) {
            long k = below(5) - 2;
            double y = Double.longBitsToDouble(Double.doubleToRawLongBits(x) + k);
            return Double.isInfinite(y) || Double.isNaN(y) ? x : y;
        }
    }

    private static double evaluate(Behavior b, String[] fields) {
        double[] n = new double[fields.length - 2];
        for (int i = 0; i < n.length; i++) {
            n[i] = Double.parseDouble(fields[i + 1]);
        }
        switch (fields[0]) {
            case "orient2d":
                assertThat(n).hasSize(6);
                return Predicates.counterclockwise(b, n[0], n[1], n[2], n[3], n[4], n[5]);
            case "incircle":
                assertThat(n).hasSize(8);
                return Predicates.incircle(b, n[0], n[1], n[2], n[3], n[4], n[5], n[6], n[7]);
            default:
                throw new IllegalStateException("unknown predicate " + fields[0]);
        }
    }

    private static int sign(double x) {
        if (x > 0.0) {
            return 1;
        } else if (x < 0.0) {
            return -1;
        } else {
            return 0;
        }
    }

    private static long bits(double x) {
        return Double.doubleToRawLongBits(x);
    }

    private static String hex(double x) {
        return hex(bits(x));
    }

    private static String hex(long bits) {
        return String.format("0x%016x", bits);
    }

    private static String[] fields(String line) {
        String trimmed = line.trim();
        return trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
    }

    private static List<String> readOracle() {
        try (InputStream in = PredicatesTest.class.getResourceAsStream(ORACLE)) {
            if (in == null) {
                throw new IllegalStateException("missing test resource " + ORACLE);
            }
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                List<String> lines = new ArrayList<>();
                String l;
                while ((l = r.readLine()) != null) {
                    lines.add(l);
                }
                return lines;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
