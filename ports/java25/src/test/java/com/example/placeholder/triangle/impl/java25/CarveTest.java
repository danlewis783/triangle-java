package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/*
 * carve.rs has no tests. These cover hull carving, which needs nothing but Mesh: holes and regions need point location.
 */
class CarveTest {

    /** The unit square v0 (0, 0), v1 (1, 0), v2 (1, 1), v3 (0, 1), as triangles A = v0 v1 v2 and B = v0 v2 v3. */
    private static final class Square {
        final Mesh m = new Mesh();
        final int a;
        final int b;

        Square(Behavior behavior) {
            m.invertices = 4;
            m.inputvertices(new double[] {0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1.0}, 4, null, null);
            m.initializetrisubpools(behavior);
            a = m.maketriangle();
            m.setorg(a, 0);
            m.setdest(a, 1);
            m.setapex(a, 2);
            b = m.maketriangle();
            m.setorg(b, 0);
            m.setdest(b, 2);
            m.setapex(b, 3);
            /* A's edge v2 -> v0 against B's edge v0 -> v2; the hull edges face dummytri. */
            m.bond(Mesh.lprev(a), b);
            m.setdummytri0(a);
            m.hullsize = 4;
            m.xmin = 0.0;
            m.ymin = 0.0;
            m.xmax = 1.0;
            m.ymax = 1.0;
        }

        /** Bond a subsegment with marker 0 to each edge. */
        void protect(int... edges) {
            for (int edge : edges) {
                m.tsbond(edge, m.makesubseg());
            }
        }

        int[] hull() {
            return new int[] {a, Mesh.lnext(a), Mesh.lnext(b), Mesh.lprev(b)};
        }
    }

    @Test
    void unprotectedHullIsEatenEntirely() {
        Behavior behavior = Behavior.parse("pQ");
        Square square = new Square(behavior);
        Mesh m = square.m;

        Carve.carveholes(m, behavior, new double[0], new double[0]);

        assertThat(m.triangles.items).isZero();
        assertThat(m.undeads).isEqualTo(4);
        for (int v = 0; v < 4; v++) {
            assertThat(m.vertextype(v)).as("type of vertex %d", v).isEqualTo(Mesh.UNDEADVERTEX);
        }
        /* Four hull edges lost, one interior edge exposed and then lost. */
        assertThat(m.hullsize).isZero();
        assertThat(m.viri.items).isZero();
        assertThat(m.eextras).isZero();
    }

    @Test
    void protectedHullKeepsEveryTriangleAndMarksTheBoundary() {
        Behavior behavior = Behavior.parse("pQ");
        Square square = new Square(behavior);
        Mesh m = square.m;
        square.protect(square.hull());

        Carve.carveholes(m, behavior, new double[0], new double[0]);

        assertThat(m.triangles.items).isEqualTo(2);
        assertThat(m.undeads).isZero();
        assertThat(m.hullsize).isEqualTo(4);
        for (int edge : square.hull()) {
            assertThat(m.mark(m.tspivot(edge))).as("marker of the subsegment on hull edge %d", edge).isEqualTo(1);
            assertThat(m.infected(edge)).isFalse();
        }
        for (int v = 0; v < 4; v++) {
            assertThat(m.vertexmark(v)).as("marker of vertex %d", v).isEqualTo(1);
        }
    }

    @Test
    void virusSpreadsThroughUnprotectedEdgesAndKillsSubsegmentsBetweenDeadTriangles() {
        Behavior behavior = Behavior.parse("pQ");
        Square square = new Square(behavior);
        Mesh m = square.m;
        /* Only A's hull edges are protected; B is infected and passes the virus to A across their shared edge. */
        square.protect(square.a, Mesh.lnext(square.a));

        Carve.carveholes(m, behavior, new double[0], new double[0]);

        assertThat(m.triangles.items).isZero();
        assertThat(m.subsegs.items).as("subsegments with dead triangles on both sides").isZero();
        assertThat(m.undeads).isEqualTo(4);
        /* infecthull marked the endpoints of A's protected edges before the virus spread. */
        assertThat(new int[] {m.vertexmark(0), m.vertexmark(1), m.vertexmark(2), m.vertexmark(3)})
                .containsExactly(1, 1, 1, 0);
    }

    @Test
    void convexMeshWithoutHolesOrRegionsIsLeftAlone() {
        Behavior behavior = Behavior.parse("pcQ");
        Square square = new Square(behavior);
        Mesh m = square.m;
        Mesh.IntPool viri = m.viri;

        Carve.carveholes(m, behavior, new double[0], new double[0]);

        assertThat(m.triangles.items).isEqualTo(2);
        assertThat(m.undeads).isZero();
        assertThat(m.viri).as("the virus pool is not replaced").isSameAs(viri);
    }
}
