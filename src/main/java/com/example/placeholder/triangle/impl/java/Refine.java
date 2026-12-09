package com.example.placeholder.triangle.impl.java;

/** Mesh quality maintenance: splitting encroached subsegments and bad triangles (refine.rs of the Rust port). */
final class Refine {

    private Refine() {}

    /**
     * Traverse the entire list of subsegments, and check each to see if it is encroached. If so, add it to the list.
     */
    private static void tallyencs(Mesh m, Behavior b) {
        m.subsegs.traversalinit();
        int ss = m.subsegtraverse();
        while (ss != -1) {
            int subsegloop = Mesh.osub(ss, 0);
            // If the segment is encroached, add it to the list.
            QualityTest.checkseg4encroach(m, b, subsegloop);
            ss = m.subsegtraverse();
        }
    }

    /** Print advice for precision problems. */
    private static void precisionerror() {
        System.out.println("Try increasing the area criterion and/or reducing the minimum");
        System.out.println("  allowable angle so that tiny triangles are not created.");
    }

    /** Is {@code eapex} inside the diametral circle of the subsegment from {@code eorg} to {@code edest}? */
    private static boolean indiametralcircle(Mesh m, int eorg, int edest, int eapex) {
        double ox = m.x(eorg);
        double oy = m.y(eorg);
        double dx = m.x(edest);
        double dy = m.y(edest);
        double ax = m.x(eapex);
        double ay = m.y(eapex);
        return (ox - ax) * (dx - ax) + (oy - ay) * (dy - ay) < 0.0;
    }

    /**
     * Split all the encroached subsegments.
     * <p>
     * Each encroached subsegment is repaired by splitting it - inserting a vertex at or near its midpoint. Newly
     * inserted vertices may encroach upon other subsegments; these are also repaired.
     *
     * @param triflaws whether one should take note of new bad triangles that result from inserting vertices to repair
     *     encroached subsegments
     */
    private static void splitencsegs(Mesh m, Behavior b, boolean triflaws) {
        // Holders for the handles the transformations update.
        int[] trihandle = new int[1];
        int[] subhandle = new int[1];
        // Note that steinerleft == -1 if an unlimited number of Steiner points is allowed.
        while (m.badsubsegs.items > 0 && m.steinerleft != 0) {
            m.badsubsegs.traversalinit();
            int encloop = m.badsubsegtraverse();
            while (encloop != -1) {
                int enc = encloop;
                if (m.steinerleft == 0) {
                    break;
                }
                int encsubseg = m.badsubsegs.encsubseg[enc];
                int subsegorg = m.badsubsegs.subsegorg[enc];
                int subsegdest = m.badsubsegs.subsegdest[enc];
                int currentenc = encsubseg & ~2;
                int eorg = m.sorg(currentenc);
                int edest = m.sdest(currentenc);
                // Make sure that this segment is still the same segment it was when it was determined to be
                // encroached. If the segment was enqueued multiple times (because several newly inserted vertices
                // encroached it), it may have already been split.
                if (!m.deadsubseg(Mesh.ss(currentenc)) && eorg == subsegorg && edest == subsegdest) {
                    // To decide where to split a segment, we need to know if the segment shares an endpoint with an
                    // adjacent segment. The concern is that, if we simply split every encroached segment in its
                    // center, two adjacent segments with a small angle between them might lead to an infinite loop;
                    // each vertex added to split one segment will encroach upon the other segment, which must then be
                    // split with a vertex that will encroach upon the first segment, and so on forever.
                    // To avoid this, imagine a set of concentric circles, whose radii are powers of two, about each
                    // segment endpoint. These concentric circles determine where the segment is split. (If both
                    // endpoints are shared with adjacent segments, split the segment in the middle, and apply the
                    // concentric circles for later splittings.)

                    // Is the origin shared with another segment?
                    int enctri = m.stpivot(currentenc);
                    int testtri = Mesh.lnext(enctri);
                    int testsh = m.tspivot(testtri);
                    boolean acuteorg = Mesh.ss(testsh) != Mesh.DUMMYSUB;
                    // Is the destination shared with another segment?
                    testtri = Mesh.lnext(testtri);
                    testsh = m.tspivot(testtri);
                    boolean acutedest = Mesh.ss(testsh) != Mesh.DUMMYSUB;

                    // If we're using Chew's algorithm (rather than Ruppert's) to define encroachment, delete free
                    // vertices from the subsegment's diametral circle.
                    if (!acuteorg && !acutedest) {
                        int eapex = m.apex(enctri);
                        while (m.vertextype(eapex) == Mesh.FREEVERTEX && indiametralcircle(m, eorg, edest, eapex)) {
                            trihandle[0] = testtri;
                            Transform.deletevertex(m, b, trihandle);
                            testtri = trihandle[0];
                            enctri = m.stpivot(currentenc);
                            eapex = m.apex(enctri);
                            testtri = Mesh.lprev(enctri);
                        }
                    }

                    // Now, check the other side of the segment, if there's a triangle there.
                    testtri = m.sym(enctri);
                    if (Mesh.tri(testtri) != Mesh.DUMMYTRI) {
                        // Is the destination shared with another segment?
                        testtri = Mesh.lnext(testtri);
                        testsh = m.tspivot(testtri);
                        boolean acutedest2 = Mesh.ss(testsh) != Mesh.DUMMYSUB;
                        acutedest = acutedest || acutedest2;
                        // Is the origin shared with another segment?
                        testtri = Mesh.lnext(testtri);
                        testsh = m.tspivot(testtri);
                        boolean acuteorg2 = Mesh.ss(testsh) != Mesh.DUMMYSUB;
                        acuteorg = acuteorg || acuteorg2;

                        // Delete free vertices from the subsegment's diametral circle.
                        if (!acuteorg2 && !acutedest2) {
                            int eapex = m.org(testtri);
                            while (m.vertextype(eapex) == Mesh.FREEVERTEX
                                    && indiametralcircle(m, eorg, edest, eapex)) {
                                trihandle[0] = testtri;
                                Transform.deletevertex(m, b, trihandle);
                                testtri = trihandle[0];
                                testtri = m.sym(enctri);
                                eapex = m.apex(testtri);
                                testtri = Mesh.lprev(testtri);
                            }
                        }
                    }

                    // Use the concentric circles if exactly one endpoint is shared with another adjacent segment.
                    double split;
                    if (acuteorg || acutedest) {
                        double eox = m.x(eorg);
                        double eoy = m.y(eorg);
                        double edx = m.x(edest);
                        double edy = m.y(edest);
                        double segmentlength = Math.sqrt((edx - eox) * (edx - eox) + (edy - eoy) * (edy - eoy));
                        // Find the power of two that most evenly splits the segment. The worst case is a 2:1 ratio
                        // between subsegment lengths.
                        double nearestpoweroftwo = 1.0;
                        while (segmentlength > 3.0 * nearestpoweroftwo) {
                            nearestpoweroftwo *= 2.0;
                        }
                        while (segmentlength < 1.5 * nearestpoweroftwo) {
                            nearestpoweroftwo *= 0.5;
                        }
                        // Where do we split the segment?
                        split = nearestpoweroftwo / segmentlength;
                        if (acutedest) {
                            split = 1.0 - split;
                        }
                    } else {
                        // If we're not worried about adjacent segments, split this segment in the middle.
                        split = 0.5;
                    }

                    // Create the new vertex.
                    int newvertex = m.vertexalloc();
                    // Interpolate its coordinate and attributes.
                    for (int i = 0; i < 2 + m.nextras; i++) {
                        double eorgi = m.vreal(eorg, i);
                        double edesti = m.vreal(edest, i);
                        m.setvreal(newvertex, i, eorgi + split * (edesti - eorgi));
                    }

                    if (!b.noexact) {
                        // Roundoff in the above calculation may yield a `newvertex` that is not precisely collinear
                        // with `eorg` and `edest`. Improve collinearity by one step of iterative refinement.
                        double eox = m.x(eorg);
                        double eoy = m.y(eorg);
                        double edx = m.x(edest);
                        double edy = m.y(edest);
                        double multiplier =
                                Predicates.counterclockwise(b, eox, eoy, edx, edy, m.x(newvertex), m.y(newvertex));
                        double divisor = (eox - edx) * (eox - edx) + (eoy - edy) * (eoy - edy);
                        if (multiplier != 0.0 && divisor != 0.0) {
                            multiplier /= divisor;
                            // Watch out for NANs.
                            if (!Double.isNaN(multiplier)) {
                                double nvx = m.x(newvertex);
                                double nvy = m.y(newvertex);
                                m.setvreal(newvertex, 0, nvx + multiplier * (edy - eoy));
                                m.setvreal(newvertex, 1, nvy + multiplier * (eox - edx));
                            }
                        }
                    }

                    int segmark = m.mark(currentenc);
                    m.setvertexmark(newvertex, segmark);
                    m.setvertextype(newvertex, Mesh.SEGMENTVERTEX);
                    // Check whether the new vertex lies on an endpoint.
                    double nvx = m.x(newvertex);
                    double nvy = m.y(newvertex);
                    if ((nvx == m.x(eorg) && nvy == m.y(eorg)) || (nvx == m.x(edest) && nvy == m.y(edest))) {
                        // I attempted to split a segment to a smaller size than can be accommodated by the finite
                        // precision of floating point arithmetic.
                        throw TriangleException.precisionExhausted(nvx, nvy);
                    }
                    // Insert the splitting vertex. This should always succeed.
                    trihandle[0] = enctri;
                    subhandle[0] = currentenc;
                    int success = Transform.insertvertex(m, b, newvertex, trihandle, subhandle, true, triflaws);
                    currentenc = subhandle[0];
                    if (success != Transform.SUCCESSFULVERTEX && success != Transform.ENCROACHINGVERTEX) {
                        throw TriangleException.internal("splitencsegs(): failure to split a segment");
                    }
                    if (m.steinerleft > 0) {
                        m.steinerleft--;
                    }
                    // Check the two new subsegments to see if they're encroached.
                    QualityTest.checkseg4encroach(m, b, currentenc);
                    currentenc = m.snext(currentenc);
                    QualityTest.checkseg4encroach(m, b, currentenc);
                }

                m.badsubsegdealloc(enc);
                encloop = m.badsubsegtraverse();
            }
        }
    }

    /** Test every triangle in the mesh for quality measures. */
    private static void tallyfaces(Mesh m, Behavior b) {
        m.triangles.traversalinit();
        int tri = m.triangletraverse();
        while (tri != -1) {
            int triangleloop = Mesh.otri(tri, 0);
            // If the triangle is bad, enqueue it.
            QualityTest.testtriangle(m, b, triangleloop);
            tri = m.triangletraverse();
        }
    }

    /**
     * Insert a vertex at the circumcenter of a triangle. Delete the newly inserted vertex if it encroaches upon a
     * segment.
     *
     * @param circumcenter scratch space for the circumcenter, at least four long
     * @param searchtri scratch space for the handle {@code insertvertex()} searches from, at least one long
     */
    private static void splittriangle(Mesh m, Behavior b, int badtri, double[] circumcenter, int[] searchtri) {
        int badotri = m.badtriangles.poortri[badtri];
        int borg = m.org(badotri);
        int bdest = m.dest(badotri);
        int bapex = m.apex(badotri);
        // Make sure that this triangle is still the same triangle it was when it was tested and determined to be of
        // bad quality. Subsequent transformations may have made it a different triangle.
        if (!m.deadtri(Mesh.tri(badotri))
                && borg == m.badtriangles.triangorg[badtri]
                && bdest == m.badtriangles.triangdest[badtri]
                && bapex == m.badtriangles.triangapex[badtri]) {
            boolean errorflag = false;
            // Create a new vertex at the triangle's circumcenter.
            int newvertex = m.vertexalloc();
            Circumcenter.findcircumcenter(
                    b, m.x(borg), m.y(borg), m.x(bdest), m.y(bdest), m.x(bapex), m.y(bapex), true, circumcenter);
            m.setvreal(newvertex, 0, circumcenter[0]);
            m.setvreal(newvertex, 1, circumcenter[1]);
            double xi = circumcenter[2];
            double eta = circumcenter[3];

            // Check whether the new vertex lies on a triangle vertex.
            double nvx = m.x(newvertex);
            double nvy = m.y(newvertex);
            if ((nvx == m.x(borg) && nvy == m.y(borg))
                    || (nvx == m.x(bdest) && nvy == m.y(bdest))
                    || (nvx == m.x(bapex) && nvy == m.y(bapex))) {
                if (!b.quiet) {
                    System.out.println("Warning:  New vertex (" + nvx + ", " + nvy + ") falls on existing vertex.");
                    errorflag = true;
                }
                m.vertexdealloc(newvertex);
            } else {
                for (int i = 2; i < 2 + m.nextras; i++) {
                    // Interpolate the vertex attributes at the circumcenter.
                    double borgi = m.vreal(borg, i);
                    double bdesti = m.vreal(bdest, i);
                    double bapexi = m.vreal(bapex, i);
                    m.setvreal(newvertex, i, borgi + xi * (bdesti - borgi) + eta * (bapexi - borgi));
                }
                // The new vertex must be in the interior, and therefore is a free vertex with a marker of zero.
                m.setvertexmark(newvertex, 0);
                m.setvertextype(newvertex, Mesh.FREEVERTEX);

                // Ensure that the handle `badotri` does not represent the longest edge of the triangle. This ensures
                // that the circumcenter must fall to the left of this edge, so point location will work. (If the
                // angle org-apex-dest exceeds 90 degrees, then the circumcenter lies outside the org-dest edge, and
                // eta is negative. Roundoff error might prevent eta from being negative when it should be, so I test
                // eta against xi.)
                if (eta < xi) {
                    badotri = Mesh.lprev(badotri);
                }

                // Insert the circumcenter, searching from the edge of the triangle, and maintain the Delaunay
                // property of the triangulation.
                searchtri[0] = badotri;
                int success = Transform.insertvertex(m, b, newvertex, searchtri, null, true, true);
                if (success == Transform.SUCCESSFULVERTEX) {
                    if (m.steinerleft > 0) {
                        m.steinerleft--;
                    }
                } else if (success == Transform.ENCROACHINGVERTEX) {
                    // If the newly inserted vertex encroaches upon a subsegment, delete the new vertex.
                    Transform.undovertex(m, b);
                    m.vertexdealloc(newvertex);
                } else if (success == Transform.VIOLATINGVERTEX) {
                    // Failed to insert the new vertex, but some subsegment was marked as being encroached.
                    m.vertexdealloc(newvertex);
                } else {
                    // success == DUPLICATEVERTEX. Couldn't insert the new vertex because a vertex is already there.
                    if (!b.quiet) {
                        System.out.println(
                                "Warning:  New vertex (" + nvx + ", " + nvy + ") falls on existing vertex.");
                        errorflag = true;
                    }
                    m.vertexdealloc(newvertex);
                }
            }
            if (errorflag) {
                System.out.println("This probably means that I am trying to refine triangles");
                System.out.println("  to a smaller size than can be accommodated by the finite");
                System.out.println("  precision of floating point arithmetic.  (You can be");
                System.out.println("  sure of this if I fail to terminate.)");
                precisionerror();
            }
        }
    }

    /**
     * Guess how large refinement will make the mesh, and make room for that.
     * <p>
     * A mesh that outgrows its arrays has them moved to larger ones, which for a mesh of a million triangles costs as
     * much as a tenth of the refinement. A guess that is too small costs no more than that, and one that is too large
     * costs memory that is never used.
     *
     * @return how many bad triangles to make room for in their pool, which does not exist yet
     */
    private static int makeroom(Mesh m, Behavior b) {
        int now = m.triangles.items;
        // Enforcing a minimum angle of 30 degrees or so on vertices scattered at random leaves three triangles for
        // each one there was.
        double expected = 4.0 * now;
        // How many triangles the area bounds alone call for; zero if there are none.
        double bounded = 0.0;
        if (b.fixedarea || b.vararea) {
            // Triangles of at most the given area average about two thirds of it once the angles are seen to as well.
            // The Rust port looks only at a bound for every triangle (-a with a number); this looks at the bounds of
            // the regions as well (-a without one), the bound for a triangle being the smaller of the two, as in
            // testtriangle().
            m.triangles.traversalinit();
            int tri = m.triangletraverse();
            while (tri != -1) {
                int triangle = Mesh.otri(tri, 0);
                int org = m.org(triangle);
                int dest = m.dest(triangle);
                int apex = m.apex(triangle);
                double orgx = m.x(org);
                double orgy = m.y(org);
                double destx = m.x(dest);
                double desty = m.y(dest);
                double apexx = m.x(apex);
                double apexy = m.y(apex);
                double cross = (destx - orgx) * (apexy - orgy) - (desty - orgy) * (apexx - orgx);
                double bound = b.fixedarea ? b.maxarea : Double.POSITIVE_INFINITY;
                if (b.vararea) {
                    double regional = m.areabound(triangle);
                    if (regional > 0.0 && regional < bound) {
                        bound = regional;
                    }
                }
                if (bound != Double.POSITIVE_INFINITY) {
                    bounded += Math.abs(cross) / bound;
                }
                tri = m.triangletraverse();
            }
            expected = maxnum(expected, bounded);
        }
        if (m.steinerleft >= 0) {
            // Each Steiner point adds two triangles at most.
            expected = minnum(expected, now + 2.0 * m.steinerleft);
        }
        // The cast turns a guess that is no number into no room at all.
        int triangles = (int) minnum(expected, (double) (1L << 30));
        int grown = Math.max(triangles - now, 0);
        try {
            m.reserve(triangles, m.vertices.length + grown / 2 + grown / 16);
        } catch (OutOfMemoryError e) {
            // Room that cannot be had is done without, as the Rust's try_reserve_exact() does.
        }
        // A triangle is queued anew each time it changes and is still bad. When the area is what is wrong with them,
        // nearly all are bad until the end; otherwise most of those to be queued are there at the start.
        return b.fixedarea || bounded > 0.0 ? triangles + triangles / 4 : now;
    }

    /** Rust's {@code f64::max}: the larger, or the operand that is a number if the other is not. */
    private static double maxnum(double a, double c) {
        if (Double.isNaN(a)) {
            return c;
        }
        if (Double.isNaN(c)) {
            return a;
        }
        return Math.max(a, c);
    }

    /** Rust's {@code f64::min}: the smaller, or the operand that is a number if the other is not. */
    private static double minnum(double a, double c) {
        if (Double.isNaN(a)) {
            return c;
        }
        if (Double.isNaN(c)) {
            return a;
        }
        return Math.min(a, c);
    }

    /**
     * Remove all the encroached subsegments and bad triangles from the triangulation.
     *
     * @param m the mesh
     * @param b the switches
     * @throws TriangleException if refinement runs out of precision, meets a degenerate edge, or reaches an
     *     impossible state
     */
    static void enforcequality(Mesh m, Behavior b) {
        if (!b.quiet) {
            System.out.println("Adding Steiner points to enforce quality.");
        }
        int badtriangles = makeroom(m, b);
        // Initialize the pool of encroached subsegments.
        m.badsubsegs = new Mesh.BadSubsegPool();
        // Test all segments to see if they're encroached.
        tallyencs(m, b);
        // Fix encroached subsegments without noting bad triangles.
        splitencsegs(m, b, false);
        // At this point, if we haven't run out of Steiner points, the triangulation should be (conforming) Delaunay.

        // Next, we worry about enforcing triangle quality.
        if (b.minangle > 0.0 || b.vararea || b.fixedarea) {
            // Initialize the pool of bad triangles.
            m.badtriangles = new Mesh.BadTriangPool();
            try {
                m.badtriangles.reserve(badtriangles);
            } catch (OutOfMemoryError e) {
                // Room that cannot be had is done without, as the Rust's try_reserve_exact() does.
            }
            // Initialize the queues of bad triangles.
            QualityTest.initbadtriqueues(m);
            // Test all triangles to see if they're bad.
            tallyfaces(m, b);
            // Initialize the pool of recently flipped triangles.
            m.flipCount = 0;
            m.checkquality = true;
            double[] circumcenter = new double[4];
            int[] searchtri = new int[1];
            while (m.badtriangles.items > 0 && m.steinerleft != 0) {
                throwfault(m);
                // Fix one bad triangle by inserting a vertex at its circumcenter.
                int badtri = QualityTest.dequeuebadtriang(m);
                if (badtri == -1) {
                    throw TriangleException.internal("bad triangle pool is nonempty but its queues are empty");
                }
                splittriangle(m, b, badtri, circumcenter, searchtri);
                if (m.badsubsegs.items > 0) {
                    // Put bad triangle back in queue for another try later.
                    QualityTest.enqueuebadtriang(m, b, badtri);
                    // Fix any encroached subsegments that resulted. Record any new bad triangles that result.
                    splitencsegs(m, b, true);
                } else {
                    // Return the bad triangle to the pool.
                    m.badtriangles.dealloc(badtri);
                }
            }
            throwfault(m);
        }
    }

    /** {@code m.fault.take()}: clear the held fault, and throw it if there was one. */
    private static void throwfault(Mesh m) {
        TriangleException fault = m.fault;
        m.fault = null;
        if (fault != null) {
            throw fault;
        }
    }
}
