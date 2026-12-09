package com.example.placeholder.triangle.impl.java25;

import org.jetbrains.annotations.Nullable;

/**
 * Segment insertion (segments.rs of the Rust port): recovering the input segments in the Delaunay triangulation, and
 * covering the convex hull with subsegments.
 * <p>
 * Where the Rust passes an {@code &mut Otri} or {@code &mut Osub}, these routines pass an {@code int[]} holder. One
 * otri holder and one osub holder serve a whole {@link #formskeleton} call: each use either holds the very handle the
 * Rust passes by reference, or lasts only for one call, with the handle kept in a local in between.
 */
final class Segments {

    private Segments() {}

    /**
     * Which vertex of the triangle found by {@code finddirection()} is collinear with the two points in question, if
     * any ({@code enum finddirectionresult}).
     */
    private enum FindDirectionResult {
        WITHIN,
        LEFTCOLLINEAR,
        RIGHTCOLLINEAR
    }

    /**
     * Find the first triangle on the path from one point to another.
     * <p>
     * Finds the triangle that intersects a line segment drawn from the origin of {@code searchtri} to the point
     * {@code searchpoint}, and returns the result in {@code searchtri}. The origin of {@code searchtri} does not
     * change, even though the triangle returned may differ from the one passed in. This routine is used to find the
     * direction to move in to get from one point to another.
     * <p>
     * The return value notes whether the destination or apex of the found triangle is collinear with the two points in
     * question.
     */
    private static FindDirectionResult finddirection(Mesh m, Behavior b, int[] searchtri, int searchpoint) {
        int startvertex = m.org(searchtri[0]);
        int rightvertex = m.dest(searchtri[0]);
        int leftvertex = m.apex(searchtri[0]);
        // Is `searchpoint` to the left?
        double leftccw = Predicates.counterclockwise(b, m.x(searchpoint), m.y(searchpoint),
                m.x(startvertex), m.y(startvertex), m.x(leftvertex), m.y(leftvertex));
        boolean leftflag = leftccw > 0.0;
        // Is `searchpoint` to the right?
        double rightccw = Predicates.counterclockwise(b, m.x(startvertex), m.y(startvertex),
                m.x(searchpoint), m.y(searchpoint), m.x(rightvertex), m.y(rightvertex));
        boolean rightflag = rightccw > 0.0;
        if (leftflag && rightflag) {
            // `searchtri` faces directly away from `searchpoint`. We could go left or right. Ask whether it's a
            // triangle or a boundary on the left.
            int checktri = m.onext(searchtri[0]);
            if (Mesh.tri(checktri) == Mesh.DUMMYTRI) {
                leftflag = false;
            } else {
                rightflag = false;
            }
        }
        while (leftflag) {
            // Turn left until satisfied.
            searchtri[0] = m.onext(searchtri[0]);
            if (Mesh.tri(searchtri[0]) == Mesh.DUMMYTRI) {
                throw TriangleException.internal(
                        "finddirection(): unable to find a triangle leading to the search point");
            }
            leftvertex = m.apex(searchtri[0]);
            rightccw = leftccw;
            leftccw = Predicates.counterclockwise(b, m.x(searchpoint), m.y(searchpoint),
                    m.x(startvertex), m.y(startvertex), m.x(leftvertex), m.y(leftvertex));
            leftflag = leftccw > 0.0;
        }
        while (rightflag) {
            // Turn right until satisfied.
            searchtri[0] = m.oprev(searchtri[0]);
            if (Mesh.tri(searchtri[0]) == Mesh.DUMMYTRI) {
                throw TriangleException.internal(
                        "finddirection(): unable to find a triangle leading to the search point");
            }
            rightvertex = m.dest(searchtri[0]);
            leftccw = rightccw;
            rightccw = Predicates.counterclockwise(b, m.x(startvertex), m.y(startvertex),
                    m.x(searchpoint), m.y(searchpoint), m.x(rightvertex), m.y(rightvertex));
            rightflag = rightccw > 0.0;
        }
        if (leftccw == 0.0) {
            return FindDirectionResult.LEFTCOLLINEAR;
        } else if (rightccw == 0.0) {
            return FindDirectionResult.RIGHTCOLLINEAR;
        } else {
            return FindDirectionResult.WITHIN;
        }
    }

    /**
     * Find the intersection of an existing segment and a segment that is being inserted. Insert a vertex at the
     * intersection, splitting an existing subsegment.
     * <p>
     * The segment being inserted connects the apex of {@code splittri} to {@code endpoint2}. {@code splitsubseg} is
     * the subsegment being split, and MUST adjoin {@code splittri}. Hence, endpoints of the subsegment being split are
     * the origin and destination of {@code splittri}.
     * <p>
     * On completion, {@code splittri} is a handle having the newly inserted intersection point as its origin, and
     * {@code endpoint1} as its destination.
     */
    private static void segmentintersection(Mesh m, Behavior b, int[] splittri, int[] splitsubseg, int endpoint2) {
        // Find the other three segment endpoints.
        int endpoint1 = m.apex(splittri[0]);
        int torg = m.org(splittri[0]);
        int tdest = m.dest(splittri[0]);
        // Segment intersection formulae; see the Antonio reference.
        double tx = m.x(tdest) - m.x(torg);
        double ty = m.y(tdest) - m.y(torg);
        double ex = m.x(endpoint2) - m.x(endpoint1);
        double ey = m.y(endpoint2) - m.y(endpoint1);
        double etx = m.x(torg) - m.x(endpoint2);
        double ety = m.y(torg) - m.y(endpoint2);
        double denom = ty * ex - tx * ey;
        if (denom == 0.0) {
            throw TriangleException.internal(
                    "segmentintersection(): attempt to find intersection of parallel segments");
        }
        double split = (ey * etx - ex * ety) / denom;
        // Create the new vertex.
        int newvertex = m.vertexalloc();
        // Interpolate its coordinate and attributes.
        for (int i = 0; i < 2 + m.nextras; i++) {
            double value = m.vreal(torg, i) + split * (m.vreal(tdest, i) - m.vreal(torg, i));
            m.setvreal(newvertex, i, value);
        }
        int splitmark = m.mark(splitsubseg[0]);
        m.setvertexmark(newvertex, splitmark);
        m.setvertextype(newvertex, Mesh.INPUTVERTEX);
        // Insert the intersection vertex. This should always succeed.
        var success = Transform.insertvertex(m, b, newvertex, splittri, splitsubseg, false, false);
        if (success != Transform.InsertVertexResult.SUCCESSFULVERTEX) {
            throw TriangleException.internal("segmentintersection(): failure to split a segment");
        }
        // Record a triangle whose origin is the new vertex.
        m.setvertex2tri(newvertex, splittri[0]);
        if (m.steinerleft > 0) {
            m.steinerleft--;
        }

        // Divide the segment into two, and correct the segment endpoints.
        splitsubseg[0] = Mesh.ssym(splitsubseg[0]);
        int opposubseg = m.spivot(splitsubseg[0]);
        m.sdissolve(splitsubseg[0]);
        m.sdissolve(opposubseg);
        do {
            m.setsegorg(splitsubseg[0], newvertex);
            splitsubseg[0] = m.snext(splitsubseg[0]);
        } while (Mesh.ss(splitsubseg[0]) != Mesh.DUMMYSUB);
        do {
            m.setsegorg(opposubseg, newvertex);
            opposubseg = m.snext(opposubseg);
        } while (Mesh.ss(opposubseg) != Mesh.DUMMYSUB);

        // Inserting the vertex may have caused edge flips. We wish to rediscover the edge connecting endpoint1 to the
        // new intersection vertex.
        finddirection(m, b, splittri, endpoint1);
        int rightvertex = m.dest(splittri[0]);
        int leftvertex = m.apex(splittri[0]);
        if (m.x(leftvertex) == m.x(endpoint1) && m.y(leftvertex) == m.y(endpoint1)) {
            splittri[0] = m.onext(splittri[0]);
        } else if (m.x(rightvertex) != m.x(endpoint1) || m.y(rightvertex) != m.y(endpoint1)) {
            throw TriangleException.internal(
                    "segmentintersection(): topological inconsistency after splitting a segment");
        }
        // `splittri` should have destination endpoint1.
    }

    /**
     * Scout the first triangle on the path from one endpoint to another, and check for completion (reaching the second
     * endpoint), a collinear vertex, or the intersection of two segments.
     * <p>
     * Returns true if the entire segment is successfully inserted, and false if the job must be finished by
     * {@link #constrainededge}.
     * <p>
     * If the first triangle on the path has the second endpoint as its destination or apex, a subsegment is inserted
     * and the job is done.
     * <p>
     * If the first triangle on the path has a destination or apex that lies on the segment, a subsegment is inserted
     * connecting the first endpoint to the collinear vertex, and the search is continued from the collinear vertex.
     * <p>
     * If the first triangle on the path has a subsegment opposite its origin, then there is a segment that intersects
     * the segment being inserted. Their intersection vertex is inserted, splitting the subsegment.
     * <p>
     * The Rust continues the search by a tail call; here it is a loop, so a segment through many collinear vertices
     * can't exhaust the stack. {@code subholder} is scratch.
     */
    private static boolean scoutsegment(
            Mesh m, Behavior b, int[] searchtri, int[] subholder, int endpoint2, int newmark) {
        while (true) {
            var collinear = finddirection(m, b, searchtri, endpoint2);
            int rightvertex = m.dest(searchtri[0]);
            int leftvertex = m.apex(searchtri[0]);
            if ((m.x(leftvertex) == m.x(endpoint2) && m.y(leftvertex) == m.y(endpoint2))
                    || (m.x(rightvertex) == m.x(endpoint2) && m.y(rightvertex) == m.y(endpoint2))) {
                // The segment is already an edge in the mesh.
                if (m.x(leftvertex) == m.x(endpoint2) && m.y(leftvertex) == m.y(endpoint2)) {
                    searchtri[0] = Mesh.lprev(searchtri[0]);
                }
                // Insert a subsegment, if there isn't already one there.
                Transform.insertsubseg(m, b, searchtri, newmark);
                return true;
            }
            switch (collinear) {
                case LEFTCOLLINEAR -> {
                    // We've collided with a vertex between the segment's endpoints. Make the collinear vertex be the
                    // triangle's origin.
                    searchtri[0] = Mesh.lprev(searchtri[0]);
                    Transform.insertsubseg(m, b, searchtri, newmark);
                }
                case RIGHTCOLLINEAR -> {
                    // We've collided with a vertex between the segment's endpoints.
                    Transform.insertsubseg(m, b, searchtri, newmark);
                    // Make the collinear vertex be the triangle's origin.
                    searchtri[0] = Mesh.lnext(searchtri[0]);
                }
                case WITHIN -> {
                    int crosstri = Mesh.lnext(searchtri[0]);
                    int crosssubseg = m.tspivot(crosstri);
                    // Check for a crossing segment.
                    if (Mesh.ss(crosssubseg) == Mesh.DUMMYSUB) {
                        return false;
                    }
                    // Insert a vertex at the intersection. `crosstri` is worked on in `searchtri`'s holder, as it
                    // becomes `searchtri` afterwards.
                    searchtri[0] = crosstri;
                    subholder[0] = crosssubseg;
                    segmentintersection(m, b, searchtri, subholder, endpoint2);
                    Transform.insertsubseg(m, b, searchtri, newmark);
                }
            }
            // Insert the remainder of the segment.
        }
    }

    /**
     * Enforce the Delaunay condition at an edge, fanning out recursively from an existing vertex. Pay special
     * attention to stacking inverted triangles.
     * <p>
     * This is a support routine for inserting segments into a constrained Delaunay triangulation.
     * <p>
     * The origin of {@code fixuptri} is treated as if it has just been inserted, and the local Delaunay condition
     * needs to be enforced. It is only enforced in one sector, however, that being the angular range defined by
     * {@code fixuptri}.
     * <p>
     * This routine also needs to make decisions regarding the "stacking" of triangles. (Read the description of
     * {@link #constrainededge} before reading on here, so you understand the algorithm.) If the position of the new
     * vertex (the origin of {@code fixuptri}) indicates that the vertex before it on the polygon is a reflex vertex,
     * then "stack" the triangle by doing nothing. ({@code fixuptri} is an inverted triangle, which is how stacked
     * triangles are identified.)
     * <p>
     * Otherwise, check whether the vertex before that was a reflex vertex. If so, perform an edge flip, thereby
     * eliminating an inverted triangle (popping it off the stack). The edge flip may result in the creation of a new
     * inverted triangle, depending on whether or not the new vertex is visible to the vertex three edges behind on the
     * polygon.
     * <p>
     * If neither of the two vertices behind the new vertex are reflex vertices, {@code fixuptri} and {@code fartri},
     * the triangle opposite it, are not inverted; hence, ensure that the edge between them is locally Delaunay.
     * <p>
     * {@code leftside} indicates whether or not {@code fixuptri} is to the left of the segment being inserted.
     * (Imagine that the segment is pointing up from endpoint1 to endpoint2.)
     * <p>
     * The Rust takes {@code fixuptri} by {@code &mut}; here it is passed by value and its final value returned.
     * {@code holder} is scratch.
     */
    private static int delaunayfixup(Mesh m, Behavior b, int[] holder, int fixuptri, boolean leftside) {
        int neartri = Mesh.lnext(fixuptri);
        int fartri = m.sym(neartri);
        // Check if the edge opposite the origin of fixuptri can be flipped.
        if (Mesh.tri(fartri) == Mesh.DUMMYTRI) {
            return fixuptri;
        }
        int faredge = m.tspivot(neartri);
        if (Mesh.ss(faredge) != Mesh.DUMMYSUB) {
            return fixuptri;
        }
        // Find all the relevant vertices.
        int nearvertex = m.apex(neartri);
        int leftvertex = m.org(neartri);
        int rightvertex = m.dest(neartri);
        int farvertex = m.apex(fartri);
        // Check whether the previous polygon vertex is a reflex vertex.
        if (leftside) {
            if (Predicates.counterclockwise(b, m.x(nearvertex), m.y(nearvertex), m.x(leftvertex), m.y(leftvertex),
                    m.x(farvertex), m.y(farvertex)) <= 0.0) {
                // leftvertex is a reflex vertex too. Nothing can be done until a convex section is found.
                return fixuptri;
            }
        } else if (Predicates.counterclockwise(b, m.x(farvertex), m.y(farvertex), m.x(rightvertex),
                m.y(rightvertex), m.x(nearvertex), m.y(nearvertex)) <= 0.0) {
            // rightvertex is a reflex vertex too. Nothing can be done until a convex section is found.
            return fixuptri;
        }
        // If fartri is not an inverted triangle, and farvertex is not a reflex vertex: as there are no reflex
        // vertices, fixuptri isn't an inverted triangle, either. Hence, test the edge between the triangles to ensure
        // it is locally Delaunay.
        if (Predicates.counterclockwise(b, m.x(rightvertex), m.y(rightvertex), m.x(leftvertex), m.y(leftvertex),
                m.x(farvertex), m.y(farvertex)) > 0.0
                && Predicates.incircle(b, m.x(leftvertex), m.y(leftvertex), m.x(farvertex), m.y(farvertex),
                        m.x(rightvertex), m.y(rightvertex), m.x(nearvertex), m.y(nearvertex)) <= 0.0) {
            return fixuptri;
        }
        // Not locally Delaunay, or fartri is inverted; go on to an edge flip, which removes it from the stack.
        holder[0] = neartri;
        Transform.flip(m, b, holder);
        // Restore the origin of fixuptri after the flip.
        fixuptri = Mesh.lprev(fixuptri);
        // Recursively process the two triangles that result from the flip.
        fixuptri = delaunayfixup(m, b, holder, fixuptri, leftside);
        delaunayfixup(m, b, holder, fartri, leftside);
        return fixuptri;
    }

    /**
     * Force a segment into a constrained Delaunay triangulation by deleting the triangles it intersects, and
     * triangulating the polygons that form on each side of it.
     * <p>
     * Generates a single subsegment connecting {@code endpoint1} to {@code endpoint2}. The triangle {@code starttri}
     * has {@code endpoint1} as its origin. {@code newmark} is the boundary marker of the segment.
     * <p>
     * To insert a segment, every triangle whose interior intersects the segment is deleted. The union of these
     * deleted triangles is a polygon (which is not necessarily monotone, but is close enough), which is divided into
     * two polygons by the new segment. This routine's task is to generate the Delaunay triangulation of these two
     * polygons.
     * <p>
     * You might think of this routine's behavior as a two-step process. The first step is to walk from endpoint1 to
     * endpoint2, flipping each edge encountered. This step creates a fan of edges connected to endpoint1, including
     * the desired edge to endpoint2. The second step enforces the Delaunay condition on each side of the segment in an
     * incremental manner: proceeding along the polygon from endpoint1 to endpoint2 (this is done independently on each
     * side of the segment), each vertex is "enforced" as if it had just been inserted, but affecting only the previous
     * vertices. The result is the same as if the vertices had been inserted in the order they appear on the polygon,
     * so the result is Delaunay.
     * <p>
     * In truth, this routine interleaves these two steps. The procedure walks from endpoint1 to endpoint2, and each
     * time an edge is encountered and flipped, the newly exposed vertex (at the far end of the flipped edge) is
     * "enforced" upon the previously flipped edges, usually affecting only one side of the polygon (depending upon
     * which side of the segment the vertex falls on).
     * <p>
     * The algorithm is complicated by the need to handle polygons that are not convex. Although the polygon is not
     * necessarily monotone, it can be triangulated in a manner similar to the stack-based algorithms for monotone
     * polygons. For each reflex vertex (local concavity) of the polygon, there will be an inverted triangle formed by
     * one of the edge flips. (An inverted triangle is one with negative area - that is, its vertices are arranged in
     * clockwise order - and is best thought of as a wrinkle in the fabric of the mesh.) Each inverted triangle can be
     * thought of as a reflex vertex pushed on the stack, waiting to be fixed later.
     * <p>
     * A reflex vertex is popped from the stack when a vertex is inserted that is visible to the reflex vertex.
     * (However, if the vertex behind the reflex vertex is not visible to the reflex vertex, a new inverted triangle
     * will take its place on the stack.) These details are handled by {@link #delaunayfixup}.
     * <p>
     * {@code holder} and {@code subholder} are scratch.
     */
    private static void constrainededge(
            Mesh m, Behavior b, int[] holder, int[] subholder, int starttri, int endpoint2, int newmark) {
        int endpoint1 = m.org(starttri);
        int fixuptri = Mesh.lnext(starttri);
        holder[0] = fixuptri;
        Transform.flip(m, b, holder);
        fixuptri = holder[0];
        // `collision` indicates whether we have found a vertex directly between endpoint1 and endpoint2.
        boolean collision = false;
        boolean done = false;
        do {
            int farvertex = m.org(fixuptri);
            // `farvertex` is the extreme point of the polygon we are "digging" to get from endpoint1 to endpoint2.
            double farx = m.x(farvertex);
            double fary = m.y(farvertex);
            double endpoint2x = m.x(endpoint2);
            double endpoint2y = m.y(endpoint2);
            if (farx == endpoint2x && fary == endpoint2y) {
                int fixuptri2 = m.oprev(fixuptri);
                // Enforce the Delaunay condition around endpoint2.
                fixuptri = delaunayfixup(m, b, holder, fixuptri, false);
                delaunayfixup(m, b, holder, fixuptri2, true);
                done = true;
            } else {
                // Check whether farvertex is to the left or right of the segment being inserted, to decide which edge
                // of fixuptri to dig through next.
                double area = Predicates.counterclockwise(
                        b, m.x(endpoint1), m.y(endpoint1), endpoint2x, endpoint2y, farx, fary);
                if (area == 0.0) {
                    // We've collided with a vertex between endpoint1 and endpoint2.
                    collision = true;
                    int fixuptri2 = m.oprev(fixuptri);
                    // Enforce the Delaunay condition around farvertex.
                    fixuptri = delaunayfixup(m, b, holder, fixuptri, false);
                    delaunayfixup(m, b, holder, fixuptri2, true);
                    done = true;
                } else {
                    if (area > 0.0) {
                        // farvertex is to the left of the segment.
                        int fixuptri2 = m.oprev(fixuptri);
                        // Enforce the Delaunay condition around farvertex, on the left side of the segment only.
                        delaunayfixup(m, b, holder, fixuptri2, true);
                        // Flip the edge that crosses the segment. After the edge is flipped, one of its endpoints is
                        // the fan vertex, and the destination of fixuptri is the fan vertex.
                        fixuptri = Mesh.lprev(fixuptri);
                    } else {
                        // farvertex is to the right of the segment.
                        fixuptri = delaunayfixup(m, b, holder, fixuptri, false);
                        // Flip the edge that crosses the segment. After the edge is flipped, one of its endpoints is
                        // the fan vertex, and the destination of fixuptri is the fan vertex.
                        fixuptri = m.oprev(fixuptri);
                    }
                    // Check for two intersecting segments.
                    int crosssubseg = m.tspivot(fixuptri);
                    if (Mesh.ss(crosssubseg) == Mesh.DUMMYSUB) {
                        // May create inverted triangle at left.
                        holder[0] = fixuptri;
                        Transform.flip(m, b, holder);
                        fixuptri = holder[0];
                    } else {
                        // We've collided with a segment between endpoint1 and endpoint2.
                        collision = true;
                        // Insert a vertex at the intersection.
                        holder[0] = fixuptri;
                        subholder[0] = crosssubseg;
                        segmentintersection(m, b, holder, subholder, endpoint2);
                        fixuptri = holder[0];
                        done = true;
                    }
                }
            }
        } while (!done);
        // Insert a subsegment to make the segment permanent.
        holder[0] = fixuptri;
        Transform.insertsubseg(m, b, holder, newmark);
        // If there was a collision with an interceding vertex, install another segment connecting that vertex with
        // endpoint2.
        if (collision) {
            // Insert the remainder of the segment.
            if (!scoutsegment(m, b, holder, subholder, endpoint2, newmark)) {
                constrainededge(m, b, holder, subholder, holder[0], endpoint2, newmark);
            }
        }
    }

    /** Insert a PSLG segment into a triangulation. {@code holder} and {@code subholder} are scratch. */
    private static void insertsegment(
            Mesh m, Behavior b, int[] holder, int[] subholder, int endpoint1, int endpoint2, int newmark) {
        // An unset vertex-to-triangle map entry holds the encoded dummy triangle.
        int unsettri = 0;

        // Find a triangle whose origin is the segment's first endpoint.
        int searchtri1 = 0;
        int checkvertex = Mesh.NONE;
        int encodedtri = m.vertex2tri(endpoint1);
        if (encodedtri != unsettri) {
            searchtri1 = encodedtri;
            checkvertex = m.org(searchtri1);
        }
        if (checkvertex != endpoint1) {
            // Find a boundary triangle to search from.
            searchtri1 = Mesh.otri(Mesh.DUMMYTRI, 0);
            searchtri1 = m.sym(searchtri1);
            // Search for the segment's first endpoint by point location.
            var located = Locate.locate(m, b, m.x(endpoint1), m.y(endpoint1), searchtri1);
            searchtri1 = located.otri();
            if (located.result() != Locate.LocateResult.ONVERTEX) {
                throw TriangleException.internal("insertsegment(): unable to locate PSLG vertex in triangulation");
            }
        }
        // Remember this triangle to improve subsequent point location.
        m.recenttri = searchtri1;
        // Scout the beginnings of a path from the first endpoint toward the second.
        holder[0] = searchtri1;
        boolean inserted = scoutsegment(m, b, holder, subholder, endpoint2, newmark);
        searchtri1 = holder[0];
        if (inserted) {
            // The segment was easily inserted.
            return;
        }
        // The first endpoint may have changed if a collision with an intervening vertex on the segment occurred.
        endpoint1 = m.org(searchtri1);

        // Find a triangle whose origin is the segment's second endpoint.
        int searchtri2 = 0;
        checkvertex = Mesh.NONE;
        encodedtri = m.vertex2tri(endpoint2);
        if (encodedtri != unsettri) {
            searchtri2 = encodedtri;
            checkvertex = m.org(searchtri2);
        }
        if (checkvertex != endpoint2) {
            // Find a boundary triangle to search from.
            searchtri2 = Mesh.otri(Mesh.DUMMYTRI, 0);
            searchtri2 = m.sym(searchtri2);
            // Search for the segment's second endpoint by point location.
            var located = Locate.locate(m, b, m.x(endpoint2), m.y(endpoint2), searchtri2);
            searchtri2 = located.otri();
            if (located.result() != Locate.LocateResult.ONVERTEX) {
                throw TriangleException.internal("insertsegment(): unable to locate PSLG vertex in triangulation");
            }
        }
        // Remember this triangle to improve subsequent point location.
        m.recenttri = searchtri2;
        // Scout the beginnings of a path from the second endpoint toward the first.
        holder[0] = searchtri2;
        inserted = scoutsegment(m, b, holder, subholder, endpoint1, newmark);
        searchtri2 = holder[0];
        if (inserted) {
            // The segment was easily inserted.
            return;
        }
        // The second endpoint may have changed if a collision with an intervening vertex on the segment occurred.
        endpoint2 = m.org(searchtri2);

        // Insert the segment directly into the triangulation.
        constrainededge(m, b, holder, subholder, searchtri1, endpoint2, newmark);
    }

    /** Cover the convex hull of a triangulation with subsegments. {@code holder} is scratch. */
    private static void markhull(Mesh m, Behavior b, int[] holder) {
        // Find a triangle handle on the hull.
        int hulltri = Mesh.otri(Mesh.DUMMYTRI, 0);
        hulltri = m.sym(hulltri);
        // Remember where we started so we know when to stop.
        int starttri = hulltri;
        // Go once counterclockwise around the convex hull.
        do {
            // Create a subsegment if there isn't already one here.
            holder[0] = hulltri;
            Transform.insertsubseg(m, b, holder, 1);
            hulltri = holder[0];
            // To find the next hull edge, go clockwise around the next vertex.
            hulltri = Mesh.lnext(hulltri);
            int nexttri = m.oprev(hulltri);
            while (Mesh.tri(nexttri) != Mesh.DUMMYTRI) {
                hulltri = nexttri;
                nexttri = m.oprev(hulltri);
            }
        } while (hulltri != starttri);
    }

    /**
     * Create the segments of a triangulation, including PSLG segments and edges on the convex hull.
     * <p>
     * {@code segmentlist} holds two vertex numbers per segment, numbered from {@code b.firstnumber()}.
     * {@code segmentmarkerlist}, if present, holds one marker per segment. Every array holds exactly its items.
     */
    static void formskeleton(Mesh m, Behavior b, int[] segmentlist, int @Nullable [] segmentmarkerlist) {
        int[] holder = new int[1];
        int[] subholder = new int[1];
        if (b.poly()) {
            if (!b.quiet()) {
                System.out.println("Recovering segments in Delaunay triangulation.");
            }
            m.insegments = segmentlist.length / 2;
            int index = 0;
            // If the input vertices are collinear, there is no triangulation, so don't try to insert segments.
            if (m.triangles.items == 0) {
                return;
            }

            // If segments are to be inserted, compute a mapping from vertices to triangles.
            if (m.insegments > 0) {
                Locate.makevertexmap(m, b);
            }

            int boundmarker = 0;
            long firstnumber = b.firstnumber();
            // Read and insert the segments.
            for (int i = 0; i < m.insegments; i++) {
                int end1 = segmentlist[index];
                index++;
                int end2 = segmentlist[index];
                index++;
                if (segmentmarkerlist != null) {
                    boundmarker = segmentmarkerlist[i];
                }
                long segmentnumber = firstnumber + i;
                if (end1 < firstnumber || end1 >= firstnumber + m.invertices) {
                    if (!b.quiet()) {
                        System.out.println("Warning:  Invalid first endpoint of segment " + segmentnumber + ".");
                    }
                } else if (end2 < firstnumber || end2 >= firstnumber + m.invertices) {
                    if (!b.quiet()) {
                        System.out.println("Warning:  Invalid second endpoint of segment " + segmentnumber + ".");
                    }
                } else {
                    // Find the vertices numbered `end1` and `end2`.
                    int endpoint1 = Mesh.getvertex(b, end1);
                    int endpoint2 = Mesh.getvertex(b, end2);
                    if (m.x(endpoint1) == m.x(endpoint2) && m.y(endpoint1) == m.y(endpoint2)) {
                        if (!b.quiet()) {
                            System.out.println(
                                    "Warning:  Endpoints of segment " + segmentnumber + " are coincident.");
                        }
                    } else {
                        insertsegment(m, b, holder, subholder, endpoint1, endpoint2, boundmarker);
                    }
                }
            }
        } else {
            m.insegments = 0;
        }
        // If the input vertices are collinear, there is no triangulation and no hull to enclose. (The C original has
        // this check only on the PSLG path above; without it, it dereferences a NULL vertex here.)
        if ((b.convex() || !b.poly()) && m.triangles.items > 0) {
            // Enclose the convex hull with subsegments.
            markhull(m, b, holder);
        }
    }
}
