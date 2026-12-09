package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class BehaviorTest {

    @Test
    void defaults() {
        Behavior b = Behavior.parse("");
        assertThat(b.firstnumber()).isEqualTo(1);
        assertThat(b.dwyer()).isTrue();
        assertThat(b.usesegments()).isFalse();
        assertThat(b.steiner()).isEqualTo(-1);
        assertThat(b.minangle()).isEqualTo(0.0);
        assertThat(b.goodangle()).isEqualTo(1.0);
        assertThat(b.offconstant()).isEqualTo(0.0);
    }

    @Test
    void qualityWithAndWithoutNumber() {
        Behavior b = Behavior.parse("pq30a0.05nzeQ");
        assertThat(b.poly() && b.quality() && b.fixedarea() && !b.vararea()).isTrue();
        assertThat(b.neighbors() && b.edgesout() && b.quiet()).isTrue();
        assertThat(b.firstnumber()).isEqualTo(0);
        assertThat(b.minangle()).isEqualTo(30.0);
        assertThat(b.maxarea()).isEqualTo(0.05);

        b = Behavior.parse("pqa");
        assertThat(b.minangle()).isEqualTo(20.0);
        assertThat(b.vararea() && !b.fixedarea()).isTrue();
    }

    @Test
    void areaAndAttributesNeedAPslg() {
        Behavior b = Behavior.parse("aA");
        assertThat(b.vararea() || b.regionattrib()).isFalse();
        assertThat(b.quality() && b.usesegments()).isTrue();
    }

    @Test
    void numbersFollowStrtod() {
        assertThat(Behavior.parse("q1.5.7").minangle()).isEqualTo(1.5);
        assertThat(Behavior.parse("q.").minangle()).isEqualTo(0.0);
        assertThat(Behavior.parse("q.5").minangle()).isEqualTo(0.5);
        assertThat(Behavior.parse("q7.").minangle()).isEqualTo(7.0);
        assertThatThrownBy(() -> Behavior.parse("a0"))
                .isInstanceOfSatisfying(TriangleException.class, e -> assertThat(e.status())
                        .isEqualTo(TriangleException.Status.MAX_AREA_NOT_POSITIVE));
        assertThatThrownBy(() -> Behavior.parse("a."))
                .isInstanceOfSatisfying(TriangleException.class, e -> assertThat(e.status())
                        .isEqualTo(TriangleException.Status.MAX_AREA_NOT_POSITIVE));
    }

    @Test
    void steinerAndNobisect() {
        Behavior b = Behavior.parse("S120YY");
        assertThat(b.steiner()).isEqualTo(120);
        assertThat(b.nobisect()).isEqualTo(2);
        assertThat(Behavior.parse("S").steiner()).isEqualTo(0);
    }

    /**
     * The angle bound is the one value Triangle takes from the math library: {@code cos} of the minimum angle. Java's
     * {@code cos} and MSVC's differ in the last bit for some angles, but not for these, which native Triangle was
     * measured to give with MSVC's runtime.
     */
    @Test
    void angleBoundsMatchMsvcForTwentyAndThirtyThreeDegrees() {
        Behavior twenty = Behavior.parse("pq");
        assertThat(Double.doubleToRawLongBits(twenty.goodangle())).isEqualTo(0x3fec41b7d167a81dL);
        assertThat(Double.doubleToRawLongBits(twenty.offconstant())).isEqualTo(0x40058d05e0524c5bL);
        Behavior thirtyThree = Behavior.parse("pq33.0");
        assertThat(Double.doubleToRawLongBits(thirtyThree.goodangle())).isEqualTo(0x3fe681fe484186b5L);
        assertThat(Double.doubleToRawLongBits(thirtyThree.offconstant())).isEqualTo(0x3ff9a83c4b3c22a9L);
    }

    @Test
    void threadsSwitch() {
        assertThat(Behavior.parse("T").threads()).isEqualTo(0);
        assertThat(Behavior.parse("T4").threads()).isEqualTo(4);
        assertThat(Behavior.parse("T99999999999").threads()).isEqualTo(Integer.MAX_VALUE);
    }
}
