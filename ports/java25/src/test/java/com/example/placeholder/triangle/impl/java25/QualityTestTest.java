package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QualityTestTest {

    /** Reading the exponent off gives what the original's loop gives. */
    @Test
    void theQueueExponentIsTheOriginalOne() {
        // Every power of two that a length can be, and its neighbors.
        for (int exponent = 0; exponent <= 1023; exponent++) {
            double power = Math.scalb(1.0, exponent);
            for (double length : new double[] {Math.nextDown(power), power, Math.nextUp(power)}) {
                check(length);
            }
            // Either side of the square root of two as well.
            double root = power * QualityTest.SQUAREROOTTWO;
            for (double length : new double[] {Math.nextDown(root), root, Math.nextUp(root)}) {
                check(length);
            }
        }
        // Numbers of no particular kind.
        long s = 7;
        for (int n = 0; n < 200_000; n++) {
            s = s * 6364136223846793005L + 1442695040888963407L;
            long exponent = (s >>> 53) % 1024;
            long fraction = s & ((1L << 52) - 1);
            check(Double.longBitsToDouble(fraction | ((1023 + exponent) << 52)));
        }
        // Numbers that are not lengths go the original's way.
        for (double length : new double[] {
                0.0, 0.5, -3.0, Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NaN}) {
            check(length);
        }
        assertThat(QualityTest.queueexponent(1.0)).isEqualTo(0);
        assertThat(QualityTest.queueexponent(2.0)).isEqualTo(1);
        assertThat(QualityTest.queueexponent(Double.POSITIVE_INFINITY)).isEqualTo(4096);
    }

    @Test
    void theSquareRootOfTwoIsCorrectlyRounded() {
        assertThat(QualityTest.SQUAREROOTTWO).isEqualTo(Math.sqrt(2.0));
    }

    private static void check(double length) {
        assertThat(QualityTest.queueexponent(length))
                .as("%s", Double.toHexString(length))
                .isEqualTo(QualityTest.queueexponentslow(length));
    }
}
