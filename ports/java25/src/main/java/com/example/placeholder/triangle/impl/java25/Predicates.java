package com.example.placeholder.triangle.impl.java25;

/**
 * Geometric primitives: the adaptive exact arithmetic predicates {@link #counterclockwise} and {@link #incircle}
 * (predicates.rs of the Rust port).
 * <p>
 * The adaptive exact arithmetic geometric predicates implemented herein are described in detail in Shewchuk's paper,
 * "Adaptive Precision Floating-Point Arithmetic and Fast Robust Geometric Predicates."
 * <p>
 * The C macros that return several values (a sum and its roundoff tail, say) are written here as the operation itself
 * at the call site followed by a call to the function that computes the tail, which performs the macro's operations in
 * the macro's order. The scratch arrays of the exact stages are allocated once per thread, so the predicates are safe
 * to call from several threads at once and allocate nothing.
 */
final class Predicates {

    /*
     * epsilon is the largest power of two such that 1.0 + epsilon = 1.0 in floating-point arithmetic. epsilon bounds
     * the relative roundoff error. It is used for floating-point error analysis.
     *
     * splitter is used to split floating-point numbers into two half-length significands for exact multiplication.
     *
     * In C, exactinit() computes both at run time; for IEEE double precision they are the constants below (the
     * exactinit unit test checks this). Constant expressions are always evaluated FP-strict in Java, so the bounds have
     * the same bits as in C.
     */

    /** {@code epsilon} = 2^-53. */
    static final double EPSILON = 1.0 / 9_007_199_254_740_992.0;

    /** {@code splitter} = 2^27 + 1. */
    static final double SPLITTER = 134_217_728.0 + 1.0;

    /* Error bounds for orientation and incircle tests. */
    static final double RESULTERRBOUND = (3.0 + 8.0 * EPSILON) * EPSILON;
    static final double CCWERRBOUNDA = (3.0 + 16.0 * EPSILON) * EPSILON;
    static final double CCWERRBOUNDB = (2.0 + 12.0 * EPSILON) * EPSILON;
    static final double CCWERRBOUNDC = (9.0 + 64.0 * EPSILON) * EPSILON * EPSILON;
    static final double ICCERRBOUNDA = (10.0 + 96.0 * EPSILON) * EPSILON;
    static final double ICCERRBOUNDB = (4.0 + 48.0 * EPSILON) * EPSILON;
    static final double ICCERRBOUNDC = (44.0 + 576.0 * EPSILON) * EPSILON * EPSILON;

    /** The scratch arrays of the exact stages, one set per thread. */
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

    private Predicates() {}

    /*
     * Which of the methods of finding the absolute values is fastest is compiler-dependent; Triangle uses a
     * comparison.
     */

    /** {@code Absolute(a)}: {@code ((a) >= 0.0 ? (a) : -(a))}. */
    private static double absolute(double a) {
        return a >= 0.0 ? a : -a;
    }

    /*
     * Many of the operations are broken up into two pieces, a main part that performs an approximate operation, and a
     * "tail" that computes the roundoff error of that operation.
     *
     * The operations Fast_Two_Sum(), Two_Sum(), Two_Diff(), Split(), and Two_Product() are all implemented as
     * described in the reference. Here each macro is its main operation, written at the call site, and a function
     * that returns its tail.
     */

    /** {@code Fast_Two_Sum_Tail(a, b, x, y)}: returns {@code y}. {@code Fast_Two_Sum()} is {@code x = a + b} first. */
    private static double fastTwoSumTail(double a, double b, double x) {
        double bvirt = x - a;
        return b - bvirt;
    }

    /** {@code Two_Sum_Tail(a, b, x, y)}: returns {@code y}. {@code Two_Sum()} is {@code x = a + b} first. */
    private static double twoSumTail(double a, double b, double x) {
        double bvirt = x - a;
        double avirt = x - bvirt;
        double bround = b - bvirt;
        double around = a - avirt;
        return around + bround;
    }

    /** {@code Two_Diff_Tail(a, b, x, y)}: returns {@code y}. {@code Two_Diff()} is {@code x = a - b} first. */
    private static double twoDiffTail(double a, double b, double x) {
        double bvirt = a - x;
        double avirt = x + bvirt;
        double bround = bvirt - b;
        double around = a - avirt;
        return around + bround;
    }

    /** {@code Split(a, ahi, alo)}: returns {@code ahi}; {@code alo} is {@code a - ahi}. */
    private static double splitHi(double a) {
        double c = SPLITTER * a;
        double abig = c - a;
        return c - abig;
    }

    /** {@code Two_Product_Tail(a, b, x, y)}: returns {@code y}. {@code Two_Product()} is {@code x = a * b} first. */
    private static double twoProductTail(double a, double b, double x) {
        double ahi = splitHi(a);
        double alo = a - ahi;
        double bhi = splitHi(b);
        double blo = b - bhi;
        double err1 = x - (ahi * bhi);
        double err2 = err1 - (alo * bhi);
        double err3 = err2 - (ahi * blo);
        return (alo * blo) - err3;
    }

    /**
     * The tail of {@code Two_Product_Presplit(a, b, bhi, blo, x, y)}: returns {@code y}, given {@code x = a * b}.
     * <p>
     * Two_Product() where one of the inputs has already been split. Avoids redundant splitting.
     */
    private static double twoProductPresplitTail(double a, double bhi, double blo, double x) {
        double ahi = splitHi(a);
        double alo = a - ahi;
        double err1 = x - (ahi * bhi);
        double err2 = err1 - (alo * bhi);
        double err3 = err2 - (ahi * blo);
        return (alo * blo) - err3;
    }

    /**
     * {@code Square_Tail(a, x, y)}: returns {@code y}. {@code Square()} is {@code x = a * a} first.
     * <p>
     * Square() can be done more quickly than Two_Product().
     */
    private static double squareTail(double a, double x) {
        double ahi = splitHi(a);
        double alo = a - ahi;
        double err1 = x - (ahi * ahi);
        double err3 = err1 - ((ahi + ahi) * alo);
        return (alo * alo) - err3;
    }

    /*
     * Macros for summing expansions of various fixed lengths. These are all unrolled versions of Expansion_Sum().
     */

    /**
     * {@code Two_Two_Sum(a1, a0, b1, b0, x3, x2, x1, x0)} into a four-component expansion, low component first: two
     * {@code Two_One_Sum()}s, each two {@code Two_Sum()}s.
     */
    private static void twoTwoSumInto(double a1, double a0, double b1, double b0, double[] x) {
        // Two_One_Sum(a1, a0, b0, _j, _0, x0)
        double i = a0 + b0;
        double x0 = twoSumTail(a0, b0, i);
        double j = a1 + i;
        double zero = twoSumTail(a1, i, j);
        // Two_One_Sum(_j, _0, b1, x3, x2, x1)
        double i2 = zero + b1;
        double x1 = twoSumTail(zero, b1, i2);
        double x3 = j + i2;
        double x2 = twoSumTail(j, i2, x3);
        x[0] = x0;
        x[1] = x1;
        x[2] = x2;
        x[3] = x3;
    }

    /**
     * {@code Two_Two_Diff(a1, a0, b1, b0, x3, x2, x1, x0)} into a four-component expansion, low component first: two
     * {@code Two_One_Diff()}s, each a {@code Two_Diff()} and a {@code Two_Sum()}.
     */
    private static void twoTwoDiffInto(double a1, double a0, double b1, double b0, double[] x) {
        // Two_One_Diff(a1, a0, b0, _j, _0, x0)
        double i = a0 - b0;
        double x0 = twoDiffTail(a0, b0, i);
        double j = a1 + i;
        double zero = twoSumTail(a1, i, j);
        // Two_One_Diff(_j, _0, b1, x3, x2, x1)
        double i2 = zero - b1;
        double x1 = twoDiffTail(zero, b1, i2);
        double x3 = j + i2;
        double x2 = twoSumTail(j, i2, x3);
        x[0] = x0;
        x[1] = x1;
        x[2] = x2;
        x[3] = x3;
    }

    /** {@code Two_Product(a, b)}, {@code Two_Product(c, d)}, then {@code Two_Two_Sum()} of the two into {@code x}. */
    private static void twoProductsSumInto(double a, double b, double c, double d, double[] x) {
        double s1 = a * b;
        double s0 = twoProductTail(a, b, s1);
        double t1 = c * d;
        double t0 = twoProductTail(c, d, t1);
        twoTwoSumInto(s1, s0, t1, t0, x);
    }

    /** {@code Two_Product(a, b)}, {@code Two_Product(c, d)}, then {@code Two_Two_Diff()} of the two into {@code x}. */
    private static void twoProductsDiffInto(double a, double b, double c, double d, double[] x) {
        double s1 = a * b;
        double s0 = twoProductTail(a, b, s1);
        double t1 = c * d;
        double t0 = twoProductTail(c, d, t1);
        twoTwoDiffInto(s1, s0, t1, t0, x);
    }

    /** {@code Square(a)}, {@code Square(b)}, then {@code Two_Two_Sum()} of the two into {@code x}. */
    private static void squaresSumInto(double a, double b, double[] x) {
        double s1 = a * a;
        double s0 = squareTail(a, s1);
        double t1 = b * b;
        double t0 = squareTail(b, t1);
        twoTwoSumInto(s1, s0, t1, t0, x);
    }

    /**
     * {@code e[i]}, where {@code i} may be one past the components in use. C reads that element (possibly past the end
     * of the array) and never uses the value.
     */
    private static double component(double[] e, int i) {
        return i < e.length ? e[i] : 0.0;
    }

    /**
     * Sum two expansions, eliminating zero components from the output expansion.
     * <p>
     * Sets h = e + f. Returns the length of h.
     * <p>
     * If round-to-even is used (as with IEEE 754), maintains the strongly nonoverlapping property. (That is, if e is
     * strongly nonoverlapping, h will be also.) Does NOT maintain the nonoverlapping or nonadjacent properties.
     */
    private static int fastExpansionSumZeroelim(int elen, double[] e, int flen, double[] f, double[] h) {
        double q;
        double qnew;
        double hh;
        double enow = e[0];
        double fnow = f[0];
        int eindex = 0;
        int findex = 0;
        if ((fnow > enow) == (fnow > -enow)) {
            q = enow;
            eindex++;
            enow = component(e, eindex);
        } else {
            q = fnow;
            findex++;
            fnow = component(f, findex);
        }
        int hindex = 0;
        if ((eindex < elen) && (findex < flen)) {
            if ((fnow > enow) == (fnow > -enow)) {
                qnew = enow + q;
                hh = fastTwoSumTail(enow, q, qnew);
                eindex++;
                enow = component(e, eindex);
            } else {
                qnew = fnow + q;
                hh = fastTwoSumTail(fnow, q, qnew);
                findex++;
                fnow = component(f, findex);
            }
            q = qnew;
            if (hh != 0.0) {
                h[hindex++] = hh;
            }
            while ((eindex < elen) && (findex < flen)) {
                if ((fnow > enow) == (fnow > -enow)) {
                    qnew = q + enow;
                    hh = twoSumTail(q, enow, qnew);
                    eindex++;
                    enow = component(e, eindex);
                } else {
                    qnew = q + fnow;
                    hh = twoSumTail(q, fnow, qnew);
                    findex++;
                    fnow = component(f, findex);
                }
                q = qnew;
                if (hh != 0.0) {
                    h[hindex++] = hh;
                }
            }
        }
        while (eindex < elen) {
            qnew = q + enow;
            hh = twoSumTail(q, enow, qnew);
            eindex++;
            enow = component(e, eindex);
            q = qnew;
            if (hh != 0.0) {
                h[hindex++] = hh;
            }
        }
        while (findex < flen) {
            qnew = q + fnow;
            hh = twoSumTail(q, fnow, qnew);
            findex++;
            fnow = component(f, findex);
            q = qnew;
            if (hh != 0.0) {
                h[hindex++] = hh;
            }
        }
        if ((q != 0.0) || (hindex == 0)) {
            h[hindex++] = q;
        }
        return hindex;
    }

    /**
     * Multiply an expansion by a scalar, eliminating zero components from the output expansion.
     * <p>
     * Sets h = be. Returns the length of h.
     * <p>
     * Maintains the nonoverlapping property. If round-to-even is used (as with IEEE 754), maintains the strongly
     * nonoverlapping and nonadjacent properties as well. (That is, if e has one of these properties, so will h.)
     */
    private static int scaleExpansionZeroelim(int elen, double[] e, double b, double[] h) {
        double bhi = splitHi(b);
        double blo = b - bhi;
        double q = e[0] * b;
        double hh = twoProductPresplitTail(e[0], bhi, blo, q);
        int hindex = 0;
        if (hh != 0.0) {
            h[hindex++] = hh;
        }
        for (int eindex = 1; eindex < elen; eindex++) {
            double enow = e[eindex];
            double product1 = enow * b;
            double product0 = twoProductPresplitTail(enow, bhi, blo, product1);
            double sum = q + product0;
            hh = twoSumTail(q, product0, sum);
            if (hh != 0.0) {
                h[hindex++] = hh;
            }
            q = product1 + sum;
            hh = fastTwoSumTail(product1, sum, q);
            if (hh != 0.0) {
                h[hindex++] = hh;
            }
        }
        if ((q != 0.0) || (hindex == 0)) {
            h[hindex++] = q;
        }
        return hindex;
    }

    /** Produce a one-word estimate of an expansion's value. */
    private static double estimate(int elen, double[] e) {
        double q = e[0];
        for (int eindex = 1; eindex < elen; eindex++) {
            q += e[eindex];
        }
        return q;
    }

    /** The adaptive (exact arithmetic) stages of {@link #counterclockwise}. */
    private static double counterclockwiseadapt(
            double pax, double pay, double pbx, double pby, double pcx, double pcy, double detsum) {
        Scratch s = SCRATCH.get();
        double[] bexp = s.ccwB;
        double[] c1 = s.ccwC1;
        double[] c2 = s.ccwC2;
        double[] d = s.ccwD;
        double[] u = s.ccwU;

        double acx = pax - pcx;
        double bcx = pbx - pcx;
        double acy = pay - pcy;
        double bcy = pby - pcy;

        twoProductsDiffInto(acx, bcy, acy, bcx, bexp);

        double det = estimate(4, bexp);
        double errbound = CCWERRBOUNDB * detsum;
        if ((det >= errbound) || (-det >= errbound)) {
            return det;
        }

        double acxtail = twoDiffTail(pax, pcx, acx);
        double bcxtail = twoDiffTail(pbx, pcx, bcx);
        double acytail = twoDiffTail(pay, pcy, acy);
        double bcytail = twoDiffTail(pby, pcy, bcy);

        if ((acxtail == 0.0) && (acytail == 0.0) && (bcxtail == 0.0) && (bcytail == 0.0)) {
            return det;
        }

        errbound = CCWERRBOUNDC * detsum + RESULTERRBOUND * absolute(det);
        det += (acx * bcytail + bcy * acxtail) - (acy * bcxtail + bcx * acytail);
        if ((det >= errbound) || (-det >= errbound)) {
            return det;
        }

        twoProductsDiffInto(acxtail, bcy, acytail, bcx, u);
        int c1length = fastExpansionSumZeroelim(4, bexp, 4, u, c1);

        twoProductsDiffInto(acx, bcytail, acy, bcxtail, u);
        int c2length = fastExpansionSumZeroelim(c1length, c1, 4, u, c2);

        twoProductsDiffInto(acxtail, bcytail, acytail, bcxtail, u);
        int dlength = fastExpansionSumZeroelim(c2length, c2, 4, u, d);

        return d[dlength - 1];
    }

    /**
     * Return a positive value if the points pa, pb, and pc occur in counterclockwise order; a negative value if they
     * occur in clockwise order; and zero if they are collinear. The result is also a rough approximation of twice the
     * signed area of the triangle defined by the three points.
     * <p>
     * Uses exact arithmetic if necessary to ensure a correct answer. The result returned is the determinant of a
     * matrix. This determinant is computed adaptively, in the sense that exact arithmetic is used only to the degree
     * it is needed to ensure that the returned value has the correct sign. Hence, this function is usually quite fast,
     * but will run more slowly when the input points are collinear or nearly so.
     * <p>
     * The original decides by the signs of the two products whether an error bound is needed at all. Those tests go
     * either way about equally often, which a processor cannot predict, so here one test that nearly always succeeds
     * comes first, and the original's sequence follows only when it fails. The result is the same in every case: the
     * test is the original's own when the products have the same sign, because the sum of their magnitudes is then
     * exactly the original's {@code detsum}, and whenever the original would go on to exact arithmetic it has just
     * failed that test.
     *
     * @param b the switches; {@code b.noexact()} skips the exact stages
     * @return the determinant, with the correct sign
     */
    static double counterclockwise(Behavior b, double pax, double pay, double pbx, double pby, double pcx, double pcy) {
        double detleft = (pax - pcx) * (pby - pcy);
        double detright = (pay - pcy) * (pbx - pcx);
        double det = detleft - detright;

        double errbound = CCWERRBOUNDA * (Math.abs(detleft) + Math.abs(detright));
        if ((det >= errbound) || (-det >= errbound) || b.noexact()) {
            return det;
        }
        return counterclockwiseslow(pax, pay, pbx, pby, pcx, pcy, detleft, detright, det);
    }

    /** The rest of {@link #counterclockwise}, as the original has it. */
    private static double counterclockwiseslow(
            double pax,
            double pay,
            double pbx,
            double pby,
            double pcx,
            double pcy,
            double detleft,
            double detright,
            double det) {
        double detsum;
        if (detleft > 0.0) {
            if (detright <= 0.0) {
                return det;
            } else {
                detsum = detleft + detright;
            }
        } else if (detleft < 0.0) {
            if (detright >= 0.0) {
                return det;
            } else {
                detsum = -detleft - detright;
            }
        } else {
            return det;
        }

        double errbound = CCWERRBOUNDA * detsum;
        if ((det >= errbound) || (-det >= errbound)) {
            return det;
        }

        return counterclockwiseadapt(pax, pay, pbx, pby, pcx, pcy, detsum);
    }

    /**
     * The adaptive (exact arithmetic) stages of {@link #incircle}.
     * <p>
     * Only the first stage is here; the rest is in {@link #incircletail}. (The Rust port splits them so as not to zero
     * the later stages' arrays on every call; here the arrays are allocated once per thread, and the split is kept to
     * follow the Rust.) Most calls end after the first stage, and all of them do when the differences of the
     * coordinates are exact, as they are for a lattice.
     */
    private static double incircleadapt(
            double pax,
            double pay,
            double pbx,
            double pby,
            double pcx,
            double pcy,
            double pdx,
            double pdy,
            double permanent) {
        Scratch s = SCRATCH.get();
        double[] bc = s.bc;
        double[] ca = s.ca;
        double[] ab = s.ab;
        double[] axbc = s.axbc;
        double[] axxbc = s.axxbc;
        double[] aybc = s.aybc;
        double[] ayybc = s.ayybc;
        double[] adet = s.adet;
        double[] bxca = s.bxca;
        double[] bxxca = s.bxxca;
        double[] byca = s.byca;
        double[] byyca = s.byyca;
        double[] bdet = s.bdet;
        double[] cxab = s.cxab;
        double[] cxxab = s.cxxab;
        double[] cyab = s.cyab;
        double[] cyyab = s.cyyab;
        double[] cdet = s.cdet;
        double[] abdet = s.abdet;
        double[] fin1 = s.fin1;

        double adx = pax - pdx;
        double bdx = pbx - pdx;
        double cdx = pcx - pdx;
        double ady = pay - pdy;
        double bdy = pby - pdy;
        double cdy = pcy - pdy;

        twoProductsDiffInto(bdx, cdy, cdx, bdy, bc);
        int axbclen = scaleExpansionZeroelim(4, bc, adx, axbc);
        int axxbclen = scaleExpansionZeroelim(axbclen, axbc, adx, axxbc);
        int aybclen = scaleExpansionZeroelim(4, bc, ady, aybc);
        int ayybclen = scaleExpansionZeroelim(aybclen, aybc, ady, ayybc);
        int alen = fastExpansionSumZeroelim(axxbclen, axxbc, ayybclen, ayybc, adet);

        twoProductsDiffInto(cdx, ady, adx, cdy, ca);
        int bxcalen = scaleExpansionZeroelim(4, ca, bdx, bxca);
        int bxxcalen = scaleExpansionZeroelim(bxcalen, bxca, bdx, bxxca);
        int bycalen = scaleExpansionZeroelim(4, ca, bdy, byca);
        int byycalen = scaleExpansionZeroelim(bycalen, byca, bdy, byyca);
        int blen = fastExpansionSumZeroelim(bxxcalen, bxxca, byycalen, byyca, bdet);

        twoProductsDiffInto(adx, bdy, bdx, ady, ab);
        int cxablen = scaleExpansionZeroelim(4, ab, cdx, cxab);
        int cxxablen = scaleExpansionZeroelim(cxablen, cxab, cdx, cxxab);
        int cyablen = scaleExpansionZeroelim(4, ab, cdy, cyab);
        int cyyablen = scaleExpansionZeroelim(cyablen, cyab, cdy, cyyab);
        int clen = fastExpansionSumZeroelim(cxxablen, cxxab, cyyablen, cyyab, cdet);

        int ablen = fastExpansionSumZeroelim(alen, adet, blen, bdet, abdet);
        int finlength = fastExpansionSumZeroelim(ablen, abdet, clen, cdet, fin1);

        double det = estimate(finlength, fin1);
        double errbound = ICCERRBOUNDB * permanent;
        if ((det >= errbound) || (-det >= errbound)) {
            return det;
        }

        double adxtail = twoDiffTail(pax, pdx, adx);
        double adytail = twoDiffTail(pay, pdy, ady);
        double bdxtail = twoDiffTail(pbx, pdx, bdx);
        double bdytail = twoDiffTail(pby, pdy, bdy);
        double cdxtail = twoDiffTail(pcx, pdx, cdx);
        double cdytail = twoDiffTail(pcy, pdy, cdy);
        if ((adxtail == 0.0)
                && (bdxtail == 0.0)
                && (cdxtail == 0.0)
                && (adytail == 0.0)
                && (bdytail == 0.0)
                && (cdytail == 0.0)) {
            return det;
        }

        return incircletail(
                s,
                adxtail, bdxtail, cdxtail, adytail, bdytail, cdytail,
                permanent,
                adx, bdx, cdx, ady, bdy, cdy,
                finlength,
                det);
    }

    /**
     * The stages of {@link #incircleadapt} after the first, given the roundoff tails of the differences, not all zero,
     * the differences {@code adx, bdx, cdx, ady, bdy, cdy}, the products {@code bc, ca, ab} (in {@code s}), and the
     * first stage's exact determinant (the first {@code finlength} components of {@code s.fin1}) and its estimate.
     */
    private static double incircletail(
            Scratch s,
            double adxtail,
            double bdxtail,
            double cdxtail,
            double adytail,
            double bdytail,
            double cdytail,
            double permanent,
            double adx,
            double bdx,
            double cdx,
            double ady,
            double bdy,
            double cdy,
            int finlength,
            double det) {
        double[] bc = s.bc;
        double[] ca = s.ca;
        double[] ab = s.ab;
        double[] aa = s.aa;
        double[] bb = s.bb;
        double[] cc = s.cc;
        double[] u = s.u;
        double[] v = s.v;
        double[] temp8 = s.temp8;
        double[] temp16a = s.temp16a;
        double[] temp16b = s.temp16b;
        double[] temp16c = s.temp16c;
        double[] temp32a = s.temp32a;
        double[] temp32b = s.temp32b;
        double[] temp48 = s.temp48;
        double[] temp64 = s.temp64;
        double[] axtbb = s.axtbb;
        double[] axtcc = s.axtcc;
        double[] aytbb = s.aytbb;
        double[] aytcc = s.aytcc;
        double[] bxtaa = s.bxtaa;
        double[] bxtcc = s.bxtcc;
        double[] bytaa = s.bytaa;
        double[] bytcc = s.bytcc;
        double[] cxtaa = s.cxtaa;
        double[] cxtbb = s.cxtbb;
        double[] cytaa = s.cytaa;
        double[] cytbb = s.cytbb;
        double[] axtbc = s.axtbc;
        double[] aytbc = s.aytbc;
        double[] bxtca = s.bxtca;
        double[] bytca = s.bytca;
        double[] cxtab = s.cxtab;
        double[] cytab = s.cytab;
        double[] axtbct = s.axtbct;
        double[] aytbct = s.aytbct;
        double[] bxtcat = s.bxtcat;
        double[] bytcat = s.bytcat;
        double[] cxtabt = s.cxtabt;
        double[] cytabt = s.cytabt;
        double[] axtbctt = s.axtbctt;
        double[] aytbctt = s.aytbctt;
        double[] bxtcatt = s.bxtcatt;
        double[] bytcatt = s.bytcatt;
        double[] cxtabtt = s.cxtabtt;
        double[] cytabtt = s.cytabtt;
        double[] abt = s.abt;
        double[] bct = s.bct;
        double[] cat = s.cat;
        double[] abtt = s.abtt;
        double[] bctt = s.bctt;
        double[] catt = s.catt;

        int temp8len;
        int temp16alen;
        int temp16blen;
        int temp16clen;
        int temp32alen;
        int temp32blen;
        int temp48len;
        int temp64len;
        /* Set in the first group of tail blocks and read again, under the same conditions, in the second. */
        int axtbclen = 0;
        int aytbclen = 0;
        int bxtcalen = 0;
        int bytcalen = 0;
        int cxtablen = 0;
        int cytablen = 0;
        double[] swap;

        double errbound = ICCERRBOUNDC * permanent + RESULTERRBOUND * absolute(det);
        det += ((adx * adx + ady * ady)
                        * ((bdx * cdytail + cdy * bdxtail) - (bdy * cdxtail + cdx * bdytail))
                        + 2.0 * (adx * adxtail + ady * adytail) * (bdx * cdy - bdy * cdx))
                + ((bdx * bdx + bdy * bdy)
                        * ((cdx * adytail + ady * cdxtail) - (cdy * adxtail + adx * cdytail))
                        + 2.0 * (bdx * bdxtail + bdy * bdytail) * (cdx * ady - cdy * adx))
                + ((cdx * cdx + cdy * cdy)
                        * ((adx * bdytail + bdy * adxtail) - (ady * bdxtail + bdx * adytail))
                        + 2.0 * (cdx * cdxtail + cdy * cdytail) * (adx * bdy - ady * bdx));
        if ((det >= errbound) || (-det >= errbound)) {
            return det;
        }

        double[] finnow = s.fin1;
        double[] finother = s.fin2;

        if ((bdxtail != 0.0) || (bdytail != 0.0) || (cdxtail != 0.0) || (cdytail != 0.0)) {
            squaresSumInto(adx, ady, aa);
        }
        if ((cdxtail != 0.0) || (cdytail != 0.0) || (adxtail != 0.0) || (adytail != 0.0)) {
            squaresSumInto(bdx, bdy, bb);
        }
        if ((adxtail != 0.0) || (adytail != 0.0) || (bdxtail != 0.0) || (bdytail != 0.0)) {
            squaresSumInto(cdx, cdy, cc);
        }

        if (adxtail != 0.0) {
            axtbclen = scaleExpansionZeroelim(4, bc, adxtail, axtbc);
            temp16alen = scaleExpansionZeroelim(axtbclen, axtbc, 2.0 * adx, temp16a);

            int axtcclen = scaleExpansionZeroelim(4, cc, adxtail, axtcc);
            temp16blen = scaleExpansionZeroelim(axtcclen, axtcc, bdy, temp16b);

            int axtbblen = scaleExpansionZeroelim(4, bb, adxtail, axtbb);
            temp16clen = scaleExpansionZeroelim(axtbblen, axtbb, -cdy, temp16c);

            temp32alen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32a);
            temp48len = fastExpansionSumZeroelim(temp16clen, temp16c, temp32alen, temp32a, temp48);
            finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
            swap = finnow;
            finnow = finother;
            finother = swap;
        }
        if (adytail != 0.0) {
            aytbclen = scaleExpansionZeroelim(4, bc, adytail, aytbc);
            temp16alen = scaleExpansionZeroelim(aytbclen, aytbc, 2.0 * ady, temp16a);

            int aytbblen = scaleExpansionZeroelim(4, bb, adytail, aytbb);
            temp16blen = scaleExpansionZeroelim(aytbblen, aytbb, cdx, temp16b);

            int aytcclen = scaleExpansionZeroelim(4, cc, adytail, aytcc);
            temp16clen = scaleExpansionZeroelim(aytcclen, aytcc, -bdx, temp16c);

            temp32alen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32a);
            temp48len = fastExpansionSumZeroelim(temp16clen, temp16c, temp32alen, temp32a, temp48);
            finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
            swap = finnow;
            finnow = finother;
            finother = swap;
        }
        if (bdxtail != 0.0) {
            bxtcalen = scaleExpansionZeroelim(4, ca, bdxtail, bxtca);
            temp16alen = scaleExpansionZeroelim(bxtcalen, bxtca, 2.0 * bdx, temp16a);

            int bxtaalen = scaleExpansionZeroelim(4, aa, bdxtail, bxtaa);
            temp16blen = scaleExpansionZeroelim(bxtaalen, bxtaa, cdy, temp16b);

            int bxtcclen = scaleExpansionZeroelim(4, cc, bdxtail, bxtcc);
            temp16clen = scaleExpansionZeroelim(bxtcclen, bxtcc, -ady, temp16c);

            temp32alen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32a);
            temp48len = fastExpansionSumZeroelim(temp16clen, temp16c, temp32alen, temp32a, temp48);
            finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
            swap = finnow;
            finnow = finother;
            finother = swap;
        }
        if (bdytail != 0.0) {
            bytcalen = scaleExpansionZeroelim(4, ca, bdytail, bytca);
            temp16alen = scaleExpansionZeroelim(bytcalen, bytca, 2.0 * bdy, temp16a);

            int bytcclen = scaleExpansionZeroelim(4, cc, bdytail, bytcc);
            temp16blen = scaleExpansionZeroelim(bytcclen, bytcc, adx, temp16b);

            int bytaalen = scaleExpansionZeroelim(4, aa, bdytail, bytaa);
            temp16clen = scaleExpansionZeroelim(bytaalen, bytaa, -cdx, temp16c);

            temp32alen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32a);
            temp48len = fastExpansionSumZeroelim(temp16clen, temp16c, temp32alen, temp32a, temp48);
            finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
            swap = finnow;
            finnow = finother;
            finother = swap;
        }
        if (cdxtail != 0.0) {
            cxtablen = scaleExpansionZeroelim(4, ab, cdxtail, cxtab);
            temp16alen = scaleExpansionZeroelim(cxtablen, cxtab, 2.0 * cdx, temp16a);

            int cxtbblen = scaleExpansionZeroelim(4, bb, cdxtail, cxtbb);
            temp16blen = scaleExpansionZeroelim(cxtbblen, cxtbb, ady, temp16b);

            int cxtaalen = scaleExpansionZeroelim(4, aa, cdxtail, cxtaa);
            temp16clen = scaleExpansionZeroelim(cxtaalen, cxtaa, -bdy, temp16c);

            temp32alen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32a);
            temp48len = fastExpansionSumZeroelim(temp16clen, temp16c, temp32alen, temp32a, temp48);
            finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
            swap = finnow;
            finnow = finother;
            finother = swap;
        }
        if (cdytail != 0.0) {
            cytablen = scaleExpansionZeroelim(4, ab, cdytail, cytab);
            temp16alen = scaleExpansionZeroelim(cytablen, cytab, 2.0 * cdy, temp16a);

            int cytaalen = scaleExpansionZeroelim(4, aa, cdytail, cytaa);
            temp16blen = scaleExpansionZeroelim(cytaalen, cytaa, bdx, temp16b);

            int cytbblen = scaleExpansionZeroelim(4, bb, cdytail, cytbb);
            temp16clen = scaleExpansionZeroelim(cytbblen, cytbb, -adx, temp16c);

            temp32alen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32a);
            temp48len = fastExpansionSumZeroelim(temp16clen, temp16c, temp32alen, temp32a, temp48);
            finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
            swap = finnow;
            finnow = finother;
            finother = swap;
        }

        if ((adxtail != 0.0) || (adytail != 0.0)) {
            int bctlen;
            int bcttlen;
            if ((bdxtail != 0.0) || (bdytail != 0.0) || (cdxtail != 0.0) || (cdytail != 0.0)) {
                twoProductsSumInto(bdxtail, cdy, bdx, cdytail, u);
                double negate = -bdy;
                double ti1 = cdxtail * negate;
                double ti0 = twoProductTail(cdxtail, negate, ti1);
                negate = -bdytail;
                double tj1 = cdx * negate;
                double tj0 = twoProductTail(cdx, negate, tj1);
                twoTwoSumInto(ti1, ti0, tj1, tj0, v);
                bctlen = fastExpansionSumZeroelim(4, u, 4, v, bct);

                twoProductsDiffInto(bdxtail, cdytail, cdxtail, bdytail, bctt);
                bcttlen = 4;
            } else {
                bct[0] = 0.0;
                bctt[0] = 0.0;
                bctlen = 1;
                bcttlen = 1;
            }

            if (adxtail != 0.0) {
                temp16alen = scaleExpansionZeroelim(axtbclen, axtbc, adxtail, temp16a);
                int axtbctlen = scaleExpansionZeroelim(bctlen, bct, adxtail, axtbct);
                temp32alen = scaleExpansionZeroelim(axtbctlen, axtbct, 2.0 * adx, temp32a);
                temp48len = fastExpansionSumZeroelim(temp16alen, temp16a, temp32alen, temp32a, temp48);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
                if (bdytail != 0.0) {
                    temp8len = scaleExpansionZeroelim(4, cc, adxtail, temp8);
                    temp16alen = scaleExpansionZeroelim(temp8len, temp8, bdytail, temp16a);
                    finlength = fastExpansionSumZeroelim(finlength, finnow, temp16alen, temp16a, finother);
                    swap = finnow;
                    finnow = finother;
                    finother = swap;
                }
                if (cdytail != 0.0) {
                    temp8len = scaleExpansionZeroelim(4, bb, -adxtail, temp8);
                    temp16alen = scaleExpansionZeroelim(temp8len, temp8, cdytail, temp16a);
                    finlength = fastExpansionSumZeroelim(finlength, finnow, temp16alen, temp16a, finother);
                    swap = finnow;
                    finnow = finother;
                    finother = swap;
                }

                temp32alen = scaleExpansionZeroelim(axtbctlen, axtbct, adxtail, temp32a);
                int axtbcttlen = scaleExpansionZeroelim(bcttlen, bctt, adxtail, axtbctt);
                temp16alen = scaleExpansionZeroelim(axtbcttlen, axtbctt, 2.0 * adx, temp16a);
                temp16blen = scaleExpansionZeroelim(axtbcttlen, axtbctt, adxtail, temp16b);
                temp32blen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32b);
                temp64len = fastExpansionSumZeroelim(temp32alen, temp32a, temp32blen, temp32b, temp64);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp64len, temp64, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
            }
            if (adytail != 0.0) {
                temp16alen = scaleExpansionZeroelim(aytbclen, aytbc, adytail, temp16a);
                int aytbctlen = scaleExpansionZeroelim(bctlen, bct, adytail, aytbct);
                temp32alen = scaleExpansionZeroelim(aytbctlen, aytbct, 2.0 * ady, temp32a);
                temp48len = fastExpansionSumZeroelim(temp16alen, temp16a, temp32alen, temp32a, temp48);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;

                temp32alen = scaleExpansionZeroelim(aytbctlen, aytbct, adytail, temp32a);
                int aytbcttlen = scaleExpansionZeroelim(bcttlen, bctt, adytail, aytbctt);
                temp16alen = scaleExpansionZeroelim(aytbcttlen, aytbctt, 2.0 * ady, temp16a);
                temp16blen = scaleExpansionZeroelim(aytbcttlen, aytbctt, adytail, temp16b);
                temp32blen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32b);
                temp64len = fastExpansionSumZeroelim(temp32alen, temp32a, temp32blen, temp32b, temp64);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp64len, temp64, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
            }
        }
        if ((bdxtail != 0.0) || (bdytail != 0.0)) {
            int catlen;
            int cattlen;
            if ((cdxtail != 0.0) || (cdytail != 0.0) || (adxtail != 0.0) || (adytail != 0.0)) {
                twoProductsSumInto(cdxtail, ady, cdx, adytail, u);
                double negate = -cdy;
                double ti1 = adxtail * negate;
                double ti0 = twoProductTail(adxtail, negate, ti1);
                negate = -cdytail;
                double tj1 = adx * negate;
                double tj0 = twoProductTail(adx, negate, tj1);
                twoTwoSumInto(ti1, ti0, tj1, tj0, v);
                catlen = fastExpansionSumZeroelim(4, u, 4, v, cat);

                twoProductsDiffInto(cdxtail, adytail, adxtail, cdytail, catt);
                cattlen = 4;
            } else {
                cat[0] = 0.0;
                catt[0] = 0.0;
                catlen = 1;
                cattlen = 1;
            }

            if (bdxtail != 0.0) {
                temp16alen = scaleExpansionZeroelim(bxtcalen, bxtca, bdxtail, temp16a);
                int bxtcatlen = scaleExpansionZeroelim(catlen, cat, bdxtail, bxtcat);
                temp32alen = scaleExpansionZeroelim(bxtcatlen, bxtcat, 2.0 * bdx, temp32a);
                temp48len = fastExpansionSumZeroelim(temp16alen, temp16a, temp32alen, temp32a, temp48);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
                if (cdytail != 0.0) {
                    temp8len = scaleExpansionZeroelim(4, aa, bdxtail, temp8);
                    temp16alen = scaleExpansionZeroelim(temp8len, temp8, cdytail, temp16a);
                    finlength = fastExpansionSumZeroelim(finlength, finnow, temp16alen, temp16a, finother);
                    swap = finnow;
                    finnow = finother;
                    finother = swap;
                }
                if (adytail != 0.0) {
                    temp8len = scaleExpansionZeroelim(4, cc, -bdxtail, temp8);
                    temp16alen = scaleExpansionZeroelim(temp8len, temp8, adytail, temp16a);
                    finlength = fastExpansionSumZeroelim(finlength, finnow, temp16alen, temp16a, finother);
                    swap = finnow;
                    finnow = finother;
                    finother = swap;
                }

                temp32alen = scaleExpansionZeroelim(bxtcatlen, bxtcat, bdxtail, temp32a);
                int bxtcattlen = scaleExpansionZeroelim(cattlen, catt, bdxtail, bxtcatt);
                temp16alen = scaleExpansionZeroelim(bxtcattlen, bxtcatt, 2.0 * bdx, temp16a);
                temp16blen = scaleExpansionZeroelim(bxtcattlen, bxtcatt, bdxtail, temp16b);
                temp32blen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32b);
                temp64len = fastExpansionSumZeroelim(temp32alen, temp32a, temp32blen, temp32b, temp64);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp64len, temp64, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
            }
            if (bdytail != 0.0) {
                temp16alen = scaleExpansionZeroelim(bytcalen, bytca, bdytail, temp16a);
                int bytcatlen = scaleExpansionZeroelim(catlen, cat, bdytail, bytcat);
                temp32alen = scaleExpansionZeroelim(bytcatlen, bytcat, 2.0 * bdy, temp32a);
                temp48len = fastExpansionSumZeroelim(temp16alen, temp16a, temp32alen, temp32a, temp48);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;

                temp32alen = scaleExpansionZeroelim(bytcatlen, bytcat, bdytail, temp32a);
                int bytcattlen = scaleExpansionZeroelim(cattlen, catt, bdytail, bytcatt);
                temp16alen = scaleExpansionZeroelim(bytcattlen, bytcatt, 2.0 * bdy, temp16a);
                temp16blen = scaleExpansionZeroelim(bytcattlen, bytcatt, bdytail, temp16b);
                temp32blen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32b);
                temp64len = fastExpansionSumZeroelim(temp32alen, temp32a, temp32blen, temp32b, temp64);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp64len, temp64, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
            }
        }
        if ((cdxtail != 0.0) || (cdytail != 0.0)) {
            int abtlen;
            int abttlen;
            if ((adxtail != 0.0) || (adytail != 0.0) || (bdxtail != 0.0) || (bdytail != 0.0)) {
                twoProductsSumInto(adxtail, bdy, adx, bdytail, u);
                double negate = -ady;
                double ti1 = bdxtail * negate;
                double ti0 = twoProductTail(bdxtail, negate, ti1);
                negate = -adytail;
                double tj1 = bdx * negate;
                double tj0 = twoProductTail(bdx, negate, tj1);
                twoTwoSumInto(ti1, ti0, tj1, tj0, v);
                abtlen = fastExpansionSumZeroelim(4, u, 4, v, abt);

                twoProductsDiffInto(adxtail, bdytail, bdxtail, adytail, abtt);
                abttlen = 4;
            } else {
                abt[0] = 0.0;
                abtt[0] = 0.0;
                abtlen = 1;
                abttlen = 1;
            }

            if (cdxtail != 0.0) {
                temp16alen = scaleExpansionZeroelim(cxtablen, cxtab, cdxtail, temp16a);
                int cxtabtlen = scaleExpansionZeroelim(abtlen, abt, cdxtail, cxtabt);
                temp32alen = scaleExpansionZeroelim(cxtabtlen, cxtabt, 2.0 * cdx, temp32a);
                temp48len = fastExpansionSumZeroelim(temp16alen, temp16a, temp32alen, temp32a, temp48);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
                if (adytail != 0.0) {
                    temp8len = scaleExpansionZeroelim(4, bb, cdxtail, temp8);
                    temp16alen = scaleExpansionZeroelim(temp8len, temp8, adytail, temp16a);
                    finlength = fastExpansionSumZeroelim(finlength, finnow, temp16alen, temp16a, finother);
                    swap = finnow;
                    finnow = finother;
                    finother = swap;
                }
                if (bdytail != 0.0) {
                    temp8len = scaleExpansionZeroelim(4, aa, -cdxtail, temp8);
                    temp16alen = scaleExpansionZeroelim(temp8len, temp8, bdytail, temp16a);
                    finlength = fastExpansionSumZeroelim(finlength, finnow, temp16alen, temp16a, finother);
                    swap = finnow;
                    finnow = finother;
                    finother = swap;
                }

                temp32alen = scaleExpansionZeroelim(cxtabtlen, cxtabt, cdxtail, temp32a);
                int cxtabttlen = scaleExpansionZeroelim(abttlen, abtt, cdxtail, cxtabtt);
                temp16alen = scaleExpansionZeroelim(cxtabttlen, cxtabtt, 2.0 * cdx, temp16a);
                temp16blen = scaleExpansionZeroelim(cxtabttlen, cxtabtt, cdxtail, temp16b);
                temp32blen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32b);
                temp64len = fastExpansionSumZeroelim(temp32alen, temp32a, temp32blen, temp32b, temp64);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp64len, temp64, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
            }
            if (cdytail != 0.0) {
                temp16alen = scaleExpansionZeroelim(cytablen, cytab, cdytail, temp16a);
                int cytabtlen = scaleExpansionZeroelim(abtlen, abt, cdytail, cytabt);
                temp32alen = scaleExpansionZeroelim(cytabtlen, cytabt, 2.0 * cdy, temp32a);
                temp48len = fastExpansionSumZeroelim(temp16alen, temp16a, temp32alen, temp32a, temp48);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp48len, temp48, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;

                temp32alen = scaleExpansionZeroelim(cytabtlen, cytabt, cdytail, temp32a);
                int cytabttlen = scaleExpansionZeroelim(abttlen, abtt, cdytail, cytabtt);
                temp16alen = scaleExpansionZeroelim(cytabttlen, cytabtt, 2.0 * cdy, temp16a);
                temp16blen = scaleExpansionZeroelim(cytabttlen, cytabtt, cdytail, temp16b);
                temp32blen = fastExpansionSumZeroelim(temp16alen, temp16a, temp16blen, temp16b, temp32b);
                temp64len = fastExpansionSumZeroelim(temp32alen, temp32a, temp32blen, temp32b, temp64);
                finlength = fastExpansionSumZeroelim(finlength, finnow, temp64len, temp64, finother);
                swap = finnow;
                finnow = finother;
                finother = swap;
            }
        }

        return finnow[finlength - 1];
    }

    /**
     * Return a positive value if the point pd lies inside the circle passing through pa, pb, and pc; a negative value
     * if it lies outside; and zero if the four points are cocircular. The points pa, pb, and pc must be in
     * counterclockwise order, or the sign of the result will be reversed.
     * <p>
     * Uses exact arithmetic if necessary to ensure a correct answer. The result returned is the determinant of a
     * matrix. This determinant is computed adaptively, in the sense that exact arithmetic is used only to the degree
     * it is needed to ensure that the returned value has the correct sign. Hence, this function is usually quite fast,
     * but will run more slowly when the input points are cocircular or nearly so.
     *
     * @param b the switches; {@code b.noexact()} skips the exact stages
     * @return the determinant, with the correct sign
     */
    static double incircle(
            Behavior b,
            double pax, double pay, double pbx, double pby, double pcx, double pcy, double pdx, double pdy) {
        double adx = pax - pdx;
        double bdx = pbx - pdx;
        double cdx = pcx - pdx;
        double ady = pay - pdy;
        double bdy = pby - pdy;
        double cdy = pcy - pdy;

        double bdxcdy = bdx * cdy;
        double cdxbdy = cdx * bdy;
        double alift = adx * adx + ady * ady;

        double cdxady = cdx * ady;
        double adxcdy = adx * cdy;
        double blift = bdx * bdx + bdy * bdy;

        double adxbdy = adx * bdy;
        double bdxady = bdx * ady;
        double clift = cdx * cdx + cdy * cdy;

        double det = alift * (bdxcdy - cdxbdy) + blift * (cdxady - adxcdy) + clift * (adxbdy - bdxady);

        if (b.noexact()) {
            return det;
        }

        /* Math.abs differs from the original's Absolute() only in the sign it gives a zero, and permanent is used
        only in comparisons. */
        double permanent = (Math.abs(bdxcdy) + Math.abs(cdxbdy)) * alift
                + (Math.abs(cdxady) + Math.abs(adxcdy)) * blift
                + (Math.abs(adxbdy) + Math.abs(bdxady)) * clift;
        double errbound = ICCERRBOUNDA * permanent;
        if ((det > errbound) || (-det > errbound)) {
            return det;
        }

        return incircleadapt(pax, pay, pbx, pby, pcx, pcy, pdx, pdy, permanent);
    }

    /**
     * The arrays of the exact stages of both predicates. The stages read only the components they have written in the
     * same call, so reusing the arrays gives the same results as the Rust's fresh zeroed ones.
     */
    private static final class Scratch {
        /* counterclockwiseadapt() */
        final double[] ccwB = new double[4];
        final double[] ccwC1 = new double[8];
        final double[] ccwC2 = new double[12];
        final double[] ccwD = new double[16];
        final double[] ccwU = new double[4];

        /* incircleadapt() */
        final double[] bc = new double[4];
        final double[] ca = new double[4];
        final double[] ab = new double[4];
        final double[] axbc = new double[8];
        final double[] axxbc = new double[16];
        final double[] aybc = new double[8];
        final double[] ayybc = new double[16];
        final double[] adet = new double[32];
        final double[] bxca = new double[8];
        final double[] bxxca = new double[16];
        final double[] byca = new double[8];
        final double[] byyca = new double[16];
        final double[] bdet = new double[32];
        final double[] cxab = new double[8];
        final double[] cxxab = new double[16];
        final double[] cyab = new double[8];
        final double[] cyyab = new double[16];
        final double[] cdet = new double[32];
        final double[] abdet = new double[64];
        /* The first stage's 96 components go straight into the tail's fin1. */
        final double[] fin1 = new double[1152];

        /* incircletail() */
        final double[] fin2 = new double[1152];
        final double[] aa = new double[4];
        final double[] bb = new double[4];
        final double[] cc = new double[4];
        final double[] u = new double[4];
        final double[] v = new double[4];
        final double[] temp8 = new double[8];
        final double[] temp16a = new double[16];
        final double[] temp16b = new double[16];
        final double[] temp16c = new double[16];
        final double[] temp32a = new double[32];
        final double[] temp32b = new double[32];
        final double[] temp48 = new double[48];
        final double[] temp64 = new double[64];
        final double[] axtbb = new double[8];
        final double[] axtcc = new double[8];
        final double[] aytbb = new double[8];
        final double[] aytcc = new double[8];
        final double[] bxtaa = new double[8];
        final double[] bxtcc = new double[8];
        final double[] bytaa = new double[8];
        final double[] bytcc = new double[8];
        final double[] cxtaa = new double[8];
        final double[] cxtbb = new double[8];
        final double[] cytaa = new double[8];
        final double[] cytbb = new double[8];
        final double[] axtbc = new double[8];
        final double[] aytbc = new double[8];
        final double[] bxtca = new double[8];
        final double[] bytca = new double[8];
        final double[] cxtab = new double[8];
        final double[] cytab = new double[8];
        final double[] axtbct = new double[16];
        final double[] aytbct = new double[16];
        final double[] bxtcat = new double[16];
        final double[] bytcat = new double[16];
        final double[] cxtabt = new double[16];
        final double[] cytabt = new double[16];
        final double[] axtbctt = new double[8];
        final double[] aytbctt = new double[8];
        final double[] bxtcatt = new double[8];
        final double[] bytcatt = new double[8];
        final double[] cxtabtt = new double[8];
        final double[] cytabtt = new double[8];
        final double[] abt = new double[8];
        final double[] bct = new double[8];
        final double[] cat = new double[8];
        final double[] abtt = new double[4];
        final double[] bctt = new double[4];
        final double[] catt = new double[4];
    }
}
