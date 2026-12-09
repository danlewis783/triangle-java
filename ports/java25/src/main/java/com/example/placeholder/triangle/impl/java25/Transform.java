package com.example.placeholder.triangle.impl.java25;

import com.example.placeholder.triangle.impl.java25.Locate.LocateResult;

import org.jetbrains.annotations.Nullable;

/**
 * Mesh transformation routines (transform.rs of the Rust port): subsegment insertion, edge flips, vertex insertion and
 * deletion, and the triangulation of the polygons that vertex deletion and segment insertion leave behind.
 * <p>
 * Terminology: a "local transformation" replaces a small set of triangles with another set of triangles. This may or
 * may not involve inserting or deleting a vertex.
 * <p>
 * The term "casing" is used to describe the set of triangles that are attached to the triangles being transformed,
 * but are not transformed themselves. Think of the casing as a fixed hollow structure inside which all the action
 * happens. A "casing" is only defined relative to a single transformation; each occurrence of a transformation will
 * involve a different casing.
 */
final class Transform {

    private Transform() {}

    /**
     * The result of a vertex insertion ({@code enum insertvertexresult}): the vertex was inserted with complete
     * success, was inserted but encroaches upon a subsegment, was not inserted because it lies on a segment, or was not
     * inserted because another vertex occupies the same location.
     */
    enum InsertVertexResult {
        SUCCESSFULVERTEX,
        ENCROACHINGVERTEX,
        VIOLATINGVERTEX,
        DUPLICATEVERTEX
    }

    /**
     * Bond the subsegment {@code osub} to the triangle edge {@code otri}, or dissolve the edge's subsegment bond if
     * {@code osub} is {@code dummysub}. Used to rebond the subsegments of a rotated quadrilateral.
     */
    private static void rebondsubseg(Mesh m, int otri, int osub) {
        if (Mesh.ss(osub) == Mesh.DUMMYSUB) {
            m.tsdissolve(otri);
        } else {
            m.tsbond(otri, osub);
        }
    }

    /**
     * Create a new subsegment and insert it between two triangles.
     * <p>
     * The new subsegment is inserted at the edge described by the handle {@code tri}. Its vertices are properly
     * initialized. The marker {@code subsegmark} is applied to the subsegment and, if appropriate, its vertices.
     *
     * @param tri element 0 is the encoded otri; it is not changed
     */
    static void insertsubseg(Mesh m, Behavior b, int[] tri, int subsegmark) {
        insertsubseg(m, tri[0], subsegmark);
    }

    /** {@link #insertsubseg(Mesh, Behavior, int[], int)} on an encoded otri. */
    private static void insertsubseg(Mesh m, int tri, int subsegmark) {
        int triorg = m.org(tri);
        int tridest = m.dest(tri);
        // Mark vertices if possible.
        if (m.vertexmark(triorg) == 0) {
            m.setvertexmark(triorg, subsegmark);
        }
        if (m.vertexmark(tridest) == 0) {
            m.setvertexmark(tridest, subsegmark);
        }
        // Check if there's already a subsegment here.
        int newsubseg = m.tspivot(tri);
        if (Mesh.ss(newsubseg) == Mesh.DUMMYSUB) {
            // Make new subsegment and initialize its vertices.
            newsubseg = m.makesubseg();
            m.setsorg(newsubseg, tridest);
            m.setsdest(newsubseg, triorg);
            m.setsegorg(newsubseg, tridest);
            m.setsegdest(newsubseg, triorg);
            // Bond new subsegment to the two triangles it is sandwiched between. Note that the facing triangle
            // `oppotri` might be equal to `dummytri` (outer space), but the new subsegment is bonded to it all the
            // same.
            m.tsbond(tri, newsubseg);
            int oppotri = m.sym(tri);
            newsubseg = Mesh.ssym(newsubseg);
            m.tsbond(oppotri, newsubseg);
            m.setmark(newsubseg, subsegmark);
        } else if (m.mark(newsubseg) == 0) {
            m.setmark(newsubseg, subsegmark);
        }
    }

    /**
     * Transform two triangles to two different triangles by flipping an edge counterclockwise within a quadrilateral.
     * <p>
     * Imagine the original triangles, abc and bad, oriented so that the shared edge ab lies in a horizontal plane,
     * with the vertex b on the left and the vertex a on the right. The vertex c lies below the edge, and the vertex d
     * lies above the edge. The {@code flipedge} handle holds the edge ab of triangle abc, and is directed left, from
     * vertex a to vertex b.
     * <p>
     * The triangles abc and bad are deleted and replaced by the triangles cdb and dca. The triangles that represent
     * abc and bad are NOT deallocated; they are reused for dca and cdb, respectively. Hence, any handles that may have
     * held the original triangles are still valid, although not directed as they were before.
     * <p>
     * Upon completion of this routine, the {@code flipedge} handle holds the edge dc of triangle dca, and is directed
     * down, from vertex d to vertex c. (Hence, the two triangles have rotated counterclockwise.)
     * <p>
     * WARNING: This transformation is geometrically valid only if the quadrilateral adbc is convex. Furthermore, this
     * transformation is valid only if there is not a subsegment between the triangles abc and bad. This routine does
     * not check either of these preconditions, and it is the responsibility of the calling routine to ensure that they
     * are met. If they are not, the streets shall be filled with wailing and gnashing of teeth.
     *
     * @param flipedge element 0 is the encoded otri; the handle value itself is not changed
     */
    static void flip(Mesh m, Behavior b, int[] flipedge) {
        flip(m, flipedge[0]);
    }

    /** {@link #flip(Mesh, Behavior, int[])} on an encoded otri. */
    private static void flip(Mesh m, int flipedge) {
        // Identify the vertices of the quadrilateral.
        int rightvertex = m.org(flipedge);
        int leftvertex = m.dest(flipedge);
        int botvertex = m.apex(flipedge);
        int top = m.sym(flipedge);
        assert Mesh.tri(top) != Mesh.DUMMYTRI : "flip(): attempt to flip on boundary";
        assert !m.checksegments || Mesh.ss(m.tspivot(flipedge)) == Mesh.DUMMYSUB : "flip(): attempt to flip a segment";
        int farvertex = m.apex(top);

        // Identify the casing of the quadrilateral.
        int topleft = Mesh.lprev(top);
        int toplcasing = m.sym(topleft);
        int topright = Mesh.lnext(top);
        int toprcasing = m.sym(topright);
        int botleft = Mesh.lnext(flipedge);
        int botlcasing = m.sym(botleft);
        int botright = Mesh.lprev(flipedge);
        int botrcasing = m.sym(botright);
        // Rotate the quadrilateral one-quarter turn counterclockwise.
        m.bond(topleft, botlcasing);
        m.bond(botleft, botrcasing);
        m.bond(botright, toprcasing);
        m.bond(topright, toplcasing);

        if (m.checksegments) {
            // Check for subsegments and rebond them to the quadrilateral.
            int toplsubseg = m.tspivot(topleft);
            int botlsubseg = m.tspivot(botleft);
            int botrsubseg = m.tspivot(botright);
            int toprsubseg = m.tspivot(topright);
            rebondsubseg(m, topright, toplsubseg);
            rebondsubseg(m, topleft, botlsubseg);
            rebondsubseg(m, botleft, botrsubseg);
            rebondsubseg(m, botright, toprsubseg);
        }

        // New vertex assignments for the rotated quadrilateral.
        m.setorg(flipedge, farvertex);
        m.setdest(flipedge, botvertex);
        m.setapex(flipedge, rightvertex);
        m.setorg(top, botvertex);
        m.setdest(top, farvertex);
        m.setapex(top, leftvertex);
    }

    /**
     * Transform two triangles to two different triangles by flipping an edge clockwise within a quadrilateral.
     * Reverses the {@code flip()} operation so that the data structures representing the triangles are back where they
     * were before the {@code flip()}.
     * <p>
     * Imagine the original triangles, abc and bad, oriented so that the shared edge ab lies in a horizontal plane,
     * with the vertex b on the left and the vertex a on the right. The vertex c lies below the edge, and the vertex d
     * lies above the edge. The {@code flipedge} handle holds the edge ab of triangle abc, and is directed left, from
     * vertex a to vertex b.
     * <p>
     * The triangles abc and bad are deleted and replaced by the triangles cdb and dca. The triangles that represent
     * abc and bad are NOT deallocated; they are reused for cdb and dca, respectively. Hence, any handles that may have
     * held the original triangles are still valid, although not directed as they were before.
     * <p>
     * Upon completion of this routine, the {@code flipedge} handle holds the edge cd of triangle cdb, and is directed
     * up, from vertex c to vertex d. (Hence, the two triangles have rotated clockwise.)
     * <p>
     * WARNING: This transformation is geometrically valid only if the quadrilateral adbc is convex. Furthermore, this
     * transformation is valid only if there is not a subsegment between the triangles abc and bad. This routine does
     * not check either of these preconditions, and it is the responsibility of the calling routine to ensure that they
     * are met. If they are not, the streets shall be filled with wailing and gnashing of teeth.
     *
     * @param flipedge element 0 is the encoded otri; the handle value itself is not changed
     */
    static void unflip(Mesh m, Behavior b, int[] flipedge) {
        unflip(m, flipedge[0]);
    }

    /** {@link #unflip(Mesh, Behavior, int[])} on an encoded otri. */
    private static void unflip(Mesh m, int flipedge) {
        // Identify the vertices of the quadrilateral.
        int rightvertex = m.org(flipedge);
        int leftvertex = m.dest(flipedge);
        int botvertex = m.apex(flipedge);
        int top = m.sym(flipedge);
        assert Mesh.tri(top) != Mesh.DUMMYTRI : "unflip(): attempt to flip on boundary";
        assert !m.checksegments || Mesh.ss(m.tspivot(flipedge)) == Mesh.DUMMYSUB
                : "unflip(): attempt to flip a subsegment";
        int farvertex = m.apex(top);

        // Identify the casing of the quadrilateral.
        int topleft = Mesh.lprev(top);
        int toplcasing = m.sym(topleft);
        int topright = Mesh.lnext(top);
        int toprcasing = m.sym(topright);
        int botleft = Mesh.lnext(flipedge);
        int botlcasing = m.sym(botleft);
        int botright = Mesh.lprev(flipedge);
        int botrcasing = m.sym(botright);
        // Rotate the quadrilateral one-quarter turn clockwise.
        m.bond(topleft, toprcasing);
        m.bond(botleft, toplcasing);
        m.bond(botright, botlcasing);
        m.bond(topright, botrcasing);

        if (m.checksegments) {
            // Check for subsegments and rebond them to the quadrilateral.
            int toplsubseg = m.tspivot(topleft);
            int botlsubseg = m.tspivot(botleft);
            int botrsubseg = m.tspivot(botright);
            int toprsubseg = m.tspivot(topright);
            rebondsubseg(m, botleft, toplsubseg);
            rebondsubseg(m, botright, botlsubseg);
            rebondsubseg(m, topright, botrsubseg);
            rebondsubseg(m, topleft, toprsubseg);
        }

        // New vertex assignments for the rotated quadrilateral.
        m.setorg(flipedge, botvertex);
        m.setdest(flipedge, farvertex);
        m.setapex(flipedge, leftvertex);
        m.setorg(top, farvertex);
        m.setdest(top, botvertex);
        m.setapex(top, rightvertex);
    }

    /**
     * Insert a vertex into a Delaunay triangulation, performing flips as necessary to maintain the Delaunay property.
     * <p>
     * The point {@code newvertex} is located. If {@code searchtri} is not on {@code dummytri}, the search for the
     * containing triangle begins from {@code searchtri}. If {@code searchtri} is on {@code dummytri}, a full point
     * location procedure is called. If {@code newvertex} is found inside a triangle, the triangle is split into three;
     * if {@code newvertex} lies on an edge, the edge is split in two, thereby splitting the two adjacent triangles into
     * four. Edge flips are used to restore the Delaunay property. If {@code newvertex} lies on an existing vertex, no
     * action is taken, and {@code DUPLICATEVERTEX} is returned. On return, {@code searchtri} is set to a handle whose
     * origin is the existing vertex.
     * <p>
     * Normally, the parameter {@code splitseg} is null, implying that no subsegment should be split. In this case, if
     * {@code newvertex} is found to lie on a segment, no action is taken, and {@code VIOLATINGVERTEX} is returned. On
     * return, {@code searchtri} is set to a handle whose primary edge is the violated subsegment.
     * <p>
     * If the calling routine wishes to split a subsegment by inserting a vertex in it, the parameter {@code splitseg}
     * should be that subsegment. In this case, {@code searchtri} MUST be the triangle handle reached by pivoting from
     * that subsegment; no point location is done.
     * <p>
     * {@code segmentflaws} and {@code triflaws} are flags that indicate whether or not there should be checks for the
     * creation of encroached subsegments or bad quality triangles. If a newly inserted vertex encroaches upon
     * subsegments, these subsegments are added to the list of subsegments to be split if {@code segmentflaws} is set.
     * If bad triangles are created, these are added to the queue if {@code triflaws} is set.
     * <p>
     * If a duplicate vertex or violated segment does not prevent the vertex from being inserted, the return value will
     * be {@code ENCROACHINGVERTEX} if the vertex encroaches upon a subsegment (and checking is enabled), or
     * {@code SUCCESSFULVERTEX} otherwise. In either case, {@code searchtri} is set to a handle whose origin is the
     * newly inserted vertex.
     * <p>
     * {@code insertvertex()} does not use {@code flip()} for reasons of speed; some information can be reused from
     * edge flip to edge flip, like the locations of subsegments.
     *
     * @param searchtri element 0 is the encoded otri to start from, and on return the one described above
     * @param splitseg null, or element 0 is the encoded osub to split; on return it holds the same value
     */
    static InsertVertexResult insertvertex(
            Mesh m, Behavior b, int newvertex, int[] searchtri, int @Nullable [] splitseg,
            boolean segmentflaws, boolean triflaws) {
        int horiz;
        LocateResult intersect;
        if (splitseg == null) {
            // Find the location of the vertex to be inserted. Check if a good starting triangle has already been
            // provided by the caller.
            double searchx = m.x(newvertex);
            double searchy = m.y(newvertex);
            var located = Mesh.tri(searchtri[0]) == Mesh.DUMMYTRI
                    // Find a boundary triangle, and search from it for a triangle containing `newvertex`.
                    ? Locate.locate(m, b, searchx, searchy, m.sym(0))
                    // Start searching from the triangle provided by the caller.
                    : Locate.preciselocate(m, b, searchx, searchy, searchtri[0], true);
            horiz = located.otri();
            intersect = located.result();
        } else {
            // The calling routine provides the subsegment in which the vertex is inserted.
            horiz = searchtri[0];
            intersect = LocateResult.ONEDGE;
        }

        if (intersect == LocateResult.ONVERTEX) {
            // There's already a vertex there. Return in `searchtri` a triangle whose origin is the existing vertex.
            searchtri[0] = horiz;
            m.recenttri = horiz;
            return InsertVertexResult.DUPLICATEVERTEX;
        }
        if (intersect == LocateResult.ONEDGE || intersect == LocateResult.OUTSIDE) {
            // The vertex falls on an edge or boundary.
            if (m.checksegments && splitseg == null) {
                // Check whether the vertex falls on a subsegment.
                int brokensubseg = m.tspivot(horiz);
                if (Mesh.ss(brokensubseg) != Mesh.DUMMYSUB) {
                    // The vertex falls on a subsegment, and hence will not be inserted.
                    if (segmentflaws) {
                        boolean enq = b.nobisect() != 2;
                        if (enq && b.nobisect() == 1) {
                            // This subsegment may be split only if it is an internal boundary.
                            int testtri = m.sym(horiz);
                            enq = Mesh.tri(testtri) != Mesh.DUMMYTRI;
                        }
                        if (enq) {
                            // Add the subsegment to the list of encroached subsegments.
                            int subsegorg = m.sorg(brokensubseg);
                            int subsegdest = m.sdest(brokensubseg);
                            m.badsubsegs.alloc(brokensubseg, subsegorg, subsegdest);
                        }
                    }
                    // Return a handle whose primary edge contains the vertex, which has not been inserted.
                    searchtri[0] = horiz;
                    m.recenttri = horiz;
                    return InsertVertexResult.VIOLATINGVERTEX;
                }
            }

            // Insert the vertex on an edge, dividing one triangle into two (if the edge lies on a boundary) or two
            // triangles into four.
            int botright = Mesh.lprev(horiz);
            int botrcasing = m.sym(botright);
            int topright = m.sym(horiz);
            // Is there a second triangle? (Or does this edge lie on a boundary?)
            boolean mirrorflag = Mesh.tri(topright) != Mesh.DUMMYTRI;
            int toprcasing = 0;
            int newtopright = 0;
            if (mirrorflag) {
                topright = Mesh.lnext(topright);
                toprcasing = m.sym(topright);
                newtopright = m.maketriangle();
            } else {
                // Splitting a boundary edge increases the number of boundary edges.
                m.hullsize++;
            }
            int newbotright = m.maketriangle();

            // Set the vertices of changed and new triangles.
            int rightvertex = m.org(horiz);
            int botvertex = m.apex(horiz);
            m.setorg(newbotright, botvertex);
            m.setdest(newbotright, rightvertex);
            m.setapex(newbotright, newvertex);
            m.setorg(horiz, newvertex);
            for (int i = 0; i < m.eextras; i++) {
                // Set the element attributes of a new triangle.
                double attrib = m.elemattribute(botright, i);
                m.setelemattribute(newbotright, i, attrib);
            }
            if (b.vararea()) {
                // Set the area constraint of a new triangle.
                double area = m.areabound(botright);
                m.setareabound(newbotright, area);
            }
            if (mirrorflag) {
                int topvertex = m.dest(topright);
                m.setorg(newtopright, rightvertex);
                m.setdest(newtopright, topvertex);
                m.setapex(newtopright, newvertex);
                m.setorg(topright, newvertex);
                for (int i = 0; i < m.eextras; i++) {
                    // Set the element attributes of another new triangle.
                    double attrib = m.elemattribute(topright, i);
                    m.setelemattribute(newtopright, i, attrib);
                }
                if (b.vararea()) {
                    // Set the area constraint of another new triangle.
                    double area = m.areabound(topright);
                    m.setareabound(newtopright, area);
                }
            }

            // There may be subsegments that need to be bonded to the new triangle(s).
            if (m.checksegments) {
                int botrsubseg = m.tspivot(botright);
                if (Mesh.ss(botrsubseg) != Mesh.DUMMYSUB) {
                    m.tsdissolve(botright);
                    m.tsbond(newbotright, botrsubseg);
                }
                if (mirrorflag) {
                    int toprsubseg = m.tspivot(topright);
                    if (Mesh.ss(toprsubseg) != Mesh.DUMMYSUB) {
                        m.tsdissolve(topright);
                        m.tsbond(newtopright, toprsubseg);
                    }
                }
            }

            // Bond the new triangle(s) to the surrounding triangles.
            m.bond(newbotright, botrcasing);
            newbotright = Mesh.lprev(newbotright);
            m.bond(newbotright, botright);
            newbotright = Mesh.lprev(newbotright);
            if (mirrorflag) {
                m.bond(newtopright, toprcasing);
                newtopright = Mesh.lnext(newtopright);
                m.bond(newtopright, topright);
                newtopright = Mesh.lnext(newtopright);
                m.bond(newtopright, newbotright);
            }

            if (splitseg != null) {
                // Split the subsegment into two.
                m.setsdest(splitseg[0], newvertex);
                int segmentorg = m.segorg(splitseg[0]);
                int segmentdest = m.segdest(splitseg[0]);
                splitseg[0] = Mesh.ssym(splitseg[0]);
                int rightsubseg = m.spivot(splitseg[0]);
                int splitmark = m.mark(splitseg[0]);
                insertsubseg(m, newbotright, splitmark);
                int newsubseg = m.tspivot(newbotright);
                m.setsegorg(newsubseg, segmentorg);
                m.setsegdest(newsubseg, segmentdest);
                m.sbond(splitseg[0], newsubseg);
                newsubseg = Mesh.ssym(newsubseg);
                m.sbond(newsubseg, rightsubseg);
                splitseg[0] = Mesh.ssym(splitseg[0]);
                // Transfer the subsegment's boundary marker to the vertex if required.
                if (m.vertexmark(newvertex) == 0) {
                    splitmark = m.mark(splitseg[0]);
                    m.setvertexmark(newvertex, splitmark);
                }
            }

            if (m.checkquality) {
                m.flipCount = 0;
                m.flipstackPush(horiz, Mesh.BISECTION);
            }

            // Position `horiz` on the first edge to check for the Delaunay property.
            horiz = Mesh.lnext(horiz);
        } else {
            // Insert the vertex in a triangle, splitting it into three.
            int botleft = Mesh.lnext(horiz);
            int botright = Mesh.lprev(horiz);
            int botlcasing = m.sym(botleft);
            int botrcasing = m.sym(botright);
            int newbotleft = m.maketriangle();
            int newbotright = m.maketriangle();

            // Set the vertices of changed and new triangles.
            int rightvertex = m.org(horiz);
            int leftvertex = m.dest(horiz);
            int botvertex = m.apex(horiz);
            m.setorg(newbotleft, leftvertex);
            m.setdest(newbotleft, botvertex);
            m.setapex(newbotleft, newvertex);
            m.setorg(newbotright, botvertex);
            m.setdest(newbotright, rightvertex);
            m.setapex(newbotright, newvertex);
            m.setapex(horiz, newvertex);
            for (int i = 0; i < m.eextras; i++) {
                // Set the element attributes of the new triangles.
                double attrib = m.elemattribute(horiz, i);
                m.setelemattribute(newbotleft, i, attrib);
                m.setelemattribute(newbotright, i, attrib);
            }
            if (b.vararea()) {
                // Set the area constraint of the new triangles.
                double area = m.areabound(horiz);
                m.setareabound(newbotleft, area);
                m.setareabound(newbotright, area);
            }

            // There may be subsegments that need to be bonded to the new triangles.
            if (m.checksegments) {
                int botlsubseg = m.tspivot(botleft);
                if (Mesh.ss(botlsubseg) != Mesh.DUMMYSUB) {
                    m.tsdissolve(botleft);
                    m.tsbond(newbotleft, botlsubseg);
                }
                int botrsubseg = m.tspivot(botright);
                if (Mesh.ss(botrsubseg) != Mesh.DUMMYSUB) {
                    m.tsdissolve(botright);
                    m.tsbond(newbotright, botrsubseg);
                }
            }

            // Bond the new triangles to the surrounding triangles.
            m.bond(newbotleft, botlcasing);
            m.bond(newbotright, botrcasing);
            newbotleft = Mesh.lnext(newbotleft);
            newbotright = Mesh.lprev(newbotright);
            m.bond(newbotleft, newbotright);
            newbotleft = Mesh.lnext(newbotleft);
            m.bond(botleft, newbotleft);
            newbotright = Mesh.lprev(newbotright);
            m.bond(botright, newbotright);

            if (m.checkquality) {
                m.flipCount = 0;
                m.flipstackPush(horiz, Mesh.TRISECTION);
            }
        }

        // The insertion is successful by default, unless an encroached subsegment is found.
        var success = InsertVertexResult.SUCCESSFULVERTEX;
        // Circle around the newly inserted vertex, checking each edge opposite it for the Delaunay property.
        // Non-Delaunay edges are flipped. `horiz` is always the edge being checked. `first` marks where to stop
        // circling.
        int first = m.org(horiz);
        int rightvertex = first;
        int leftvertex = m.dest(horiz);
        // Circle until finished.
        while (true) {
            // By default, the edge will be flipped.
            boolean doflip = true;

            if (m.checksegments) {
                // Check for a subsegment, which cannot be flipped.
                int checksubseg = m.tspivot(horiz);
                if (Mesh.ss(checksubseg) != Mesh.DUMMYSUB) {
                    // The edge is a subsegment and cannot be flipped.
                    doflip = false;
                    // Does the new vertex encroach upon this subsegment?
                    if (segmentflaws && QualityTest.checkseg4encroach(m, b, checksubseg) != 0) {
                        success = InsertVertexResult.ENCROACHINGVERTEX;
                    }
                }
            }

            if (doflip) {
                // Check if the edge is a boundary edge.
                int top = m.sym(horiz);
                if (Mesh.tri(top) == Mesh.DUMMYTRI) {
                    // The edge is a boundary edge and cannot be flipped.
                    doflip = false;
                } else {
                    // Find the vertex on the other side of the edge.
                    int farvertex = m.apex(top);
                    // Test whether the edge is locally Delaunay.
                    doflip = Predicates.incircle(
                            b,
                            m.x(leftvertex), m.y(leftvertex),
                            m.x(newvertex), m.y(newvertex),
                            m.x(rightvertex), m.y(rightvertex),
                            m.x(farvertex), m.y(farvertex)) > 0.0;
                    if (doflip) {
                        // We made it! Flip the edge `horiz` by rotating its containing quadrilateral (the two
                        // triangles adjacent to `horiz`).
                        // Identify the casing of the quadrilateral.
                        int topleft = Mesh.lprev(top);
                        int toplcasing = m.sym(topleft);
                        int topright = Mesh.lnext(top);
                        int toprcasing = m.sym(topright);
                        int botleft = Mesh.lnext(horiz);
                        int botlcasing = m.sym(botleft);
                        int botright = Mesh.lprev(horiz);
                        int botrcasing = m.sym(botright);
                        // Rotate the quadrilateral one-quarter turn counterclockwise.
                        m.bond(topleft, botlcasing);
                        m.bond(botleft, botrcasing);
                        m.bond(botright, toprcasing);
                        m.bond(topright, toplcasing);
                        if (m.checksegments) {
                            // Check for subsegments and rebond them to the quadrilateral.
                            int toplsubseg = m.tspivot(topleft);
                            int botlsubseg = m.tspivot(botleft);
                            int botrsubseg = m.tspivot(botright);
                            int toprsubseg = m.tspivot(topright);
                            rebondsubseg(m, topright, toplsubseg);
                            rebondsubseg(m, topleft, botlsubseg);
                            rebondsubseg(m, botleft, botrsubseg);
                            rebondsubseg(m, botright, toprsubseg);
                        }
                        // New vertex assignments for the rotated quadrilateral.
                        m.setorg(horiz, farvertex);
                        m.setdest(horiz, newvertex);
                        m.setapex(horiz, rightvertex);
                        m.setorg(top, newvertex);
                        m.setdest(top, farvertex);
                        m.setapex(top, leftvertex);
                        for (int i = 0; i < m.eextras; i++) {
                            // Take the average of the two triangles' attributes.
                            double attrib = 0.5 * (m.elemattribute(top, i) + m.elemattribute(horiz, i));
                            m.setelemattribute(top, i, attrib);
                            m.setelemattribute(horiz, i, attrib);
                        }
                        if (b.vararea()) {
                            double area;
                            if (m.areabound(top) <= 0.0 || m.areabound(horiz) <= 0.0) {
                                area = -1.0;
                            } else {
                                // Take the average of the two triangles' area constraints. This prevents small area
                                // constraints from migrating a long, long way from their original location due to
                                // flips.
                                area = 0.5 * (m.areabound(top) + m.areabound(horiz));
                            }
                            m.setareabound(top, area);
                            m.setareabound(horiz, area);
                        }

                        if (m.checkquality) {
                            m.flipstackPush(horiz, Mesh.FLIP);
                        }
                        // On the next iterations, consider the two edges that were exposed (this is, are now visible
                        // to the newly inserted vertex) by the edge flip.
                        horiz = Mesh.lprev(horiz);
                        leftvertex = farvertex;
                    }
                }
            }
            if (!doflip) {
                // The handle `horiz` is accepted as locally Delaunay.
                if (triflaws) {
                    // Check the triangle `horiz` for quality.
                    QualityTest.testtriangle(m, b, horiz);
                }
                // Look for the next edge around the newly inserted vertex.
                horiz = Mesh.lnext(horiz);
                int testtri = m.sym(horiz);
                // Check for finishing a complete revolution about the new vertex, or falling outside of the
                // triangulation. The latter will happen when a vertex is inserted at a boundary.
                if (leftvertex == first || Mesh.tri(testtri) == Mesh.DUMMYTRI) {
                    // We're done. Return a triangle whose origin is the new vertex.
                    searchtri[0] = Mesh.lnext(horiz);
                    m.recenttri = Mesh.lnext(horiz);
                    return success;
                }
                // Finish finding the next edge around the newly inserted vertex.
                horiz = Mesh.lnext(testtri);
                rightvertex = leftvertex;
                leftvertex = m.dest(horiz);
            }
        }
    }

    /**
     * Find the Delaunay triangulation of a polygon that has a certain "nice" shape. This includes the polygons that
     * result from deletion of a vertex or insertion of a segment.
     * <p>
     * This is a conceptually difficult routine. The starting assumption is that we have a polygon with n sides. n - 1
     * of these sides are currently represented as edges in the mesh. One side, called the "base", need not be.
     * <p>
     * Inside the polygon is a structure I call a "fan", consisting of n - 1 triangles that share a common origin. For
     * each of these triangles, the edge opposite the origin is one of the sides of the polygon. The primary edge of
     * each triangle is the edge directed from the origin to the destination; note that this is not the same edge that
     * is a side of the polygon. {@code firstedge} is the primary edge of the first triangle. From there, the triangles
     * follow in counterclockwise order about the polygon, until {@code lastedge}, the primary edge of the last
     * triangle. {@code firstedge} and {@code lastedge} are probably connected to other triangles beyond the extremes of
     * the fan, but their identity is not important, as long as the fan remains connected to them.
     * <p>
     * Imagine the polygon oriented so that its base is at the bottom. This puts {@code firstedge} on the far right, and
     * {@code lastedge} on the far left. The right vertex of the base is the destination of {@code firstedge}, and the
     * left vertex of the base is the apex of {@code lastedge}.
     * <p>
     * The challenge now is to find the right sequence of edge flips to transform the fan into a Delaunay triangulation
     * of the polygon. Each edge flip effectively removes one triangle from the fan, committing it to the polygon. The
     * resulting polygon has one fewer edge. If {@code doflip} is set, the final flip will be performed, resulting in a
     * fan of one (useless?) triangle. If {@code doflip} is not set, the final flip is not performed, resulting in a fan
     * of two triangles, and an unfinished triangular polygon that is not yet filled out with a single triangle. On
     * completion of the routine, {@code lastedge} is the last remaining triangle, or the leftmost of the last two.
     * <p>
     * Although the flips are performed in the order described above, the decisions about what flips to perform are
     * made in precisely the reverse order. The recursive {@code triangulatepolygon()} procedure makes a decision, uses
     * up to two recursive calls to triangulate the "subproblems" (polygons with fewer edges), and then performs an edge
     * flip.
     * <p>
     * The "decision" it makes is which vertex of the polygon should be connected to the base. This decision is made by
     * testing every possible vertex. Once the best vertex is found, the two edges that connect this vertex to the base
     * become the bases for two smaller polygons. These are triangulated recursively. Unfortunately, this approach can
     * take O(n^2) time not only in the worst case, but in many common cases. It's rarely a big deal for vertex
     * deletion, where n is rarely larger than ten, but it could be a big deal for segment insertion, especially if
     * there's a lot of long segments that each cut many triangles.
     * <p>
     * The {@code edgecount} parameter is the number of sides of the polygon, including its base. {@code triflaws} is a
     * flag that determines whether the new triangles should be tested for quality, and enqueued if they are bad.
     *
     * @param firstedge element 0 is the encoded otri; it is not changed
     * @param lastedge element 0 is the encoded otri; on return it holds the base triangle
     */
    static void triangulatepolygon(
            Mesh m, Behavior b, int[] firstedge, int[] lastedge, int edgecount, boolean doflip, boolean triflaws) {
        lastedge[0] = triangulatepolygon(m, b, firstedge[0], lastedge[0], edgecount, doflip, triflaws);
    }

    /**
     * {@link #triangulatepolygon(Mesh, Behavior, int[], int[], int, boolean, boolean)} on encoded otris.
     *
     * @return the new value of {@code lastedge}: the base triangle
     */
    private static int triangulatepolygon(
            Mesh m, Behavior b, int firstedge, int lastedge, int edgecount, boolean doflip, boolean triflaws) {
        // Identify the base vertices.
        int leftbasevertex = m.apex(lastedge);
        int rightbasevertex = m.dest(firstedge);
        // Find the best vertex to connect the base to.
        int besttri = m.onext(firstedge);
        int bestvertex = m.dest(besttri);
        int testtri = besttri;
        int bestnumber = 1;
        for (int i = 2; i <= edgecount - 2; i++) {
            testtri = m.onext(testtri);
            int testvertex = m.dest(testtri);
            // Is this a better vertex?
            if (Predicates.incircle(
                    b,
                    m.x(leftbasevertex), m.y(leftbasevertex),
                    m.x(rightbasevertex), m.y(rightbasevertex),
                    m.x(bestvertex), m.y(bestvertex),
                    m.x(testvertex), m.y(testvertex)) > 0.0) {
                besttri = testtri;
                bestvertex = testvertex;
                bestnumber = i;
            }
        }
        if (bestnumber > 1) {
            // Recursively triangulate the smaller polygon on the right.
            int tempedge = m.oprev(besttri);
            triangulatepolygon(m, b, firstedge, tempedge, bestnumber + 1, true, triflaws);
        }
        if (bestnumber < edgecount - 2) {
            // Recursively triangulate the smaller polygon on the left.
            int tempedge = m.sym(besttri);
            triangulatepolygon(m, b, besttri, lastedge, edgecount - bestnumber, true, triflaws);
            // Find `besttri` again; it may have been lost to edge flips.
            besttri = m.sym(tempedge);
        }
        if (doflip) {
            // Do one final edge flip.
            flip(m, besttri);
            if (triflaws) {
                // Check the quality of the newly committed triangle.
                testtri = m.sym(besttri);
                QualityTest.testtriangle(m, b, testtri);
            }
        }
        // Return the base triangle.
        return besttri;
    }

    /**
     * Delete a vertex from a Delaunay triangulation, ensuring that the triangulation remains Delaunay.
     * <p>
     * The origin of {@code deltri} is deleted. The union of the triangles adjacent to this vertex is a polygon, for
     * which the Delaunay triangulation is found. Two triangles are removed from the mesh.
     * <p>
     * Only interior vertices that do not lie on segments or boundaries may be deleted.
     *
     * @param deltri element 0 is the encoded otri; the handle value itself is not changed
     */
    static void deletevertex(Mesh m, Behavior b, int[] deltri) {
        int del = deltri[0];
        int delvertex = m.org(del);
        m.vertexdealloc(delvertex);

        // Count the degree of the vertex being deleted.
        int countingtri = m.onext(del);
        int edgecount = 1;
        while (del != countingtri) {
            assert Mesh.tri(countingtri) != Mesh.DUMMYTRI : "deletevertex(): attempt to delete boundary vertex";
            edgecount++;
            countingtri = m.onext(countingtri);
        }

        assert edgecount >= 3 : "deletevertex(): vertex has degree " + edgecount;
        if (edgecount > 3) {
            // Triangulate the polygon defined by the union of all triangles adjacent to the vertex being deleted.
            // Check the quality of the resulting triangles.
            int firstedge = m.onext(del);
            int lastedge = m.oprev(del);
            triangulatepolygon(m, b, firstedge, lastedge, edgecount, false, b.nobisect() == 0);
        }
        // Splice out two triangles.
        int deltriright = Mesh.lprev(del);
        int lefttri = m.dnext(del);
        int leftcasing = m.sym(lefttri);
        int righttri = m.oprev(deltriright);
        int rightcasing = m.sym(righttri);
        m.bond(del, leftcasing);
        m.bond(deltriright, rightcasing);
        int leftsubseg = m.tspivot(lefttri);
        if (Mesh.ss(leftsubseg) != Mesh.DUMMYSUB) {
            m.tsbond(del, leftsubseg);
        }
        int rightsubseg = m.tspivot(righttri);
        if (Mesh.ss(rightsubseg) != Mesh.DUMMYSUB) {
            m.tsbond(deltriright, rightsubseg);
        }

        // Set the new origin of `deltri` and check its quality.
        int neworg = m.org(lefttri);
        m.setorg(del, neworg);
        if (b.nobisect() == 0) {
            QualityTest.testtriangle(m, b, del);
        }

        // Delete the two spliced-out triangles.
        m.triangledealloc(Mesh.tri(lefttri));
        m.triangledealloc(Mesh.tri(righttri));
    }

    /**
     * Undo the most recent vertex insertion.
     * <p>
     * Walks through the list of transformations (flips and a vertex insertion) in the reverse of the order in which
     * they were done, and undoes them. The inserted vertex is removed from the triangulation and deallocated. Two
     * triangles (possibly just one) are also deallocated.
     */
    static void undovertex(Mesh m, Behavior b) {
        // Walk through the list of transformations (flips and a vertex insertion) in the reverse of the order in which
        // they were done, and undo them. The vertex insertion is always the bottom of the stack.
        while (m.flipCount > 0) {
            m.flipCount--;
            // Find a triangle involved in the last unreversed transformation.
            int fliptri = m.flipTri[m.flipCount];
            byte kind = m.flipKind[m.flipCount];

            // We are reversing one of three transformations: a trisection of one triangle into three (by inserting a
            // vertex in the triangle), a bisection of two triangles into four (by inserting a vertex in an edge), or
            // an edge flip.
            if (kind == Mesh.TRISECTION) {
                // Restore a triangle that was split into three triangles, so it is again one triangle.
                int botleft = m.dprev(fliptri);
                botleft = Mesh.lnext(botleft);
                int botright = m.onext(fliptri);
                botright = Mesh.lprev(botright);
                int botlcasing = m.sym(botleft);
                int botrcasing = m.sym(botright);
                int botvertex = m.dest(botleft);

                m.setapex(fliptri, botvertex);
                fliptri = Mesh.lnext(fliptri);
                m.bond(fliptri, botlcasing);
                int botlsubseg = m.tspivot(botleft);
                m.tsbond(fliptri, botlsubseg);
                fliptri = Mesh.lnext(fliptri);
                m.bond(fliptri, botrcasing);
                int botrsubseg = m.tspivot(botright);
                m.tsbond(fliptri, botrsubseg);

                // Delete the two spliced-out triangles.
                m.triangledealloc(Mesh.tri(botleft));
                m.triangledealloc(Mesh.tri(botright));
            } else if (kind == Mesh.BISECTION) {
                // Restore two triangles that were split into four triangles, so they are again two triangles.
                int gluetri = Mesh.lprev(fliptri);
                int botright = m.sym(gluetri);
                botright = Mesh.lnext(botright);
                int botrcasing = m.sym(botright);
                int rightvertex = m.dest(botright);

                m.setorg(fliptri, rightvertex);
                m.bond(gluetri, botrcasing);
                int botrsubseg = m.tspivot(botright);
                m.tsbond(gluetri, botrsubseg);

                // Delete the spliced-out triangle.
                m.triangledealloc(Mesh.tri(botright));

                gluetri = m.sym(fliptri);
                if (Mesh.tri(gluetri) != Mesh.DUMMYTRI) {
                    gluetri = Mesh.lnext(gluetri);
                    int topright = m.dnext(gluetri);
                    int toprcasing = m.sym(topright);

                    m.setorg(gluetri, rightvertex);
                    m.bond(gluetri, toprcasing);
                    int toprsubseg = m.tspivot(topright);
                    m.tsbond(gluetri, toprsubseg);

                    // Delete the spliced-out triangle.
                    m.triangledealloc(Mesh.tri(topright));
                }
            } else {
                // Undo an edge flip.
                unflip(m, fliptri);
            }
        }
    }
}
