package com.example.placeholder.triangle.impl.java;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CircumcenterTest {

    /** Without exact arithmetic or an off-center, a right triangle's circumcenter is its hypotenuse's middle. */
    @Test
    void findsTheCircumcenterOfARightTriangle() {
        Behavior b = Behavior.parse("X");
        double[] result = new double[4];
        Circumcenter.findcircumcenter(b, 0.0, 0.0, 2.0, 0.0, 0.0, 2.0, false, result);
        assertThat(result).containsExactly(1.0, 1.0, 0.5, 0.5);
    }
}
