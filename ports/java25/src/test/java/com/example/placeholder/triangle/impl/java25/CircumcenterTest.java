package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CircumcenterTest {

    /** Without exact arithmetic or an off-center, a right triangle's circumcenter is its hypotenuse's middle. */
    @Test
    void findsTheCircumcenterOfARightTriangle() {
        var b = Behavior.parse("X");
        assertThat(Circumcenter.findcircumcenter(b, 0.0, 0.0, 2.0, 0.0, 0.0, 2.0, false))
                .isEqualTo(new Circumcenter.SplitPoint(1.0, 1.0, 0.5, 0.5));
    }
}
