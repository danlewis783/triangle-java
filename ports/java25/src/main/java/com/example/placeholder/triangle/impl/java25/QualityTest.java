package com.example.placeholder.triangle.impl.java25;

import java.util.Arrays;

/**
 * Mesh quality testing: the bad triangle queues and the tests that decide whether a subsegment is encroached or a
 * triangle needs splitting (qualitytest.rs of the Rust port).
 */
final class QualityTest {

    private QualityTest() {}

    /** The square root of two, correctly rounded. */
    static final double SQUAREROOTTWO = 1.4142135623730951;

    /** Number of bad triangle queues. */
    static final int QUEUES = 4096;

    /** For each shortest edge of {@link #testtriangle}, the first of the other two edges. */
    private static final int[] FIRSTOTHER = {1, 0, 0};

    /** For each shortest edge of {@link #testtriangle}, the second of the other two edges. */
    private static final int[] SECONDOTHER = {2, 2, 1};

    /**
     * Empty the bad triangle queues (done inline by {@code enforcequality()} in C).
     *
     * @param m the mesh
     */
    static void initbadtriqueues(Mesh m) {
        m.queuefront = new int[QUEUES];
        Arrays.fill(m.queuefront, -1);
        m.queuetail = new int[QUEUES];
        Arrays.fill(m.queuetail, -1);
        m.nextnonemptyq = new int[QUEUES];
        m.firstnonemptyq = -1;
    }

    /**
     * Add a bad triangle record to the end of a queue.
     * <p>
     * There are 4096 queues, to give priority to shorter edges.
     *
     * @param m the mesh
     * @param b the switches
     * @param badtri the slot of the bad triangle record
     */
    static void enqueuebadtriang(Mesh m, Behavior b, int badtri) {
        double key = m.badtriangles.key[badtri];
        // Determine the appropriate queue to put the bad triangle into. The key is the square of its shortest edge
        // length.
        double length;
        boolean posexponent;
        if (key >= 1.0) {
            length = key;
            posexponent = true;
        } else {
            length = 1.0 / key;
            posexponent = false;
        }
        int exponent = queueexponent(length);
        // `exponent` is now in the range 0...2047 for IEEE double precision. Choose a queue in the range 0...4095. The
        // shortest edges have the highest priority (queue 4095).
        int queuenumber = posexponent ? 2047 - exponent : 2048 + exponent;
        // A key of zero or infinity (an edge too short or too long for its length to be squared) yields a queue number
        // outside that range, with which the C original wrote outside its arrays. Note the fault, which
        // `enforcequality()` reports before it splits another triangle, and use the nearest queue in the meantime.
        if (queuenumber < 0 || queuenumber > 4095) {
            if (m.fault == null) {
                m.fault = TriangleException.degenerateEdge();
            }
        }
        queuenumber = Math.min(Math.max(queuenumber, 0), 4095);
        int q = queuenumber;

        // Are we inserting into an empty queue?
        if (m.queuefront[q] == -1) {
            // Will this become the highest-priority queue?
            if (queuenumber > m.firstnonemptyq) {
                m.nextnonemptyq[q] = m.firstnonemptyq;
                m.firstnonemptyq = queuenumber;
            } else {
                // Find the queue with next higher priority.
                int i = q + 1;
                while (m.queuefront[i] == -1) {
                    i++;
                }
                // Mark the newly nonempty queue as following a higher-priority queue.
                m.nextnonemptyq[q] = m.nextnonemptyq[i];
                m.nextnonemptyq[i] = queuenumber;
            }
            // Put the bad triangle at the beginning of the (empty) queue.
            m.queuefront[q] = badtri;
        } else {
            int tail = m.queuetail[q];
            if (tail != -1) {
                // Add the bad triangle to the end of an already nonempty queue.
                m.badtriangles.nexttriang[tail] = badtri;
            }
        }
        // Maintain a pointer to the last triangle of the queue.
        m.queuetail[q] = badtri;
        // Newly enqueued bad triangle has no successor in the queue.
        m.badtriangles.nexttriang[badtri] = -1;
    }

    /**
     * {@code length} is approximately squareroot(2.0) to what exponent?
     * <p>
     * The original finds out by repeated squaring of two ({@link #queueexponentslow}). All that does to a number of
     * ordinary size is to halve it until it is in (1, 2], counting the halvings, which is to read off the number's
     * binary exponent: one less for a power of two, which ends up as 2 and not as 1. The count is doubled, and one is
     * added if what is left is more than the square root of two.
     *
     * @param length the number
     * @return the exponent
     */
    static int queueexponent(double length) {
        if (!(length >= 1.0 && !Double.isInfinite(length) && !Double.isNaN(length))) {
            return queueexponentslow(length);
        }
        long bits = Double.doubleToRawLongBits(length);
        int exponent = (int) (bits >>> 52) - 1023;
        long fraction = bits & ((1L << 52) - 1);
        if (fraction == 0) {
            // A power of two. One itself is not halved at all.
            return Math.max(2 * exponent - 1, 0);
        }
        double reduced = Double.longBitsToDouble(fraction | (1023L << 52));
        return 2 * exponent + (reduced > SQUAREROOTTWO ? 1 : 0);
    }

    /**
     * {@link #queueexponent} as the original works it out.
     *
     * @param length the number
     * @return the exponent
     */
    static int queueexponentslow(double length) {
        // `length` is approximately 2.0 to what exponent? The following code determines the answer in time
        // logarithmic in the exponent.
        int exponent = 0;
        while (length > 2.0) {
            // Find an approximation by repeated squaring of two.
            int expincrement = 1;
            double multiplier = 0.5;
            while (length * multiplier * multiplier > 1.0) {
                expincrement *= 2;
                multiplier *= multiplier;
            }
            // Reduce the value of `length`, then iterate if necessary.
            exponent += expincrement;
            length *= multiplier;
        }
        // `length` is approximately squareroot(2.0) to what exponent?
        return 2 * exponent + (length > SQUAREROOTTWO ? 1 : 0);
    }

    /**
     * Allocate a bad triangle record for a triangle and add it to a queue.
     *
     * @param m the mesh
     * @param b the switches
     * @param enqtri the triangle, an encoded otri
     * @param minedge the square of its shortest edge length
     * @param enqapex its apex
     * @param enqorg its origin
     * @param enqdest its destination
     */
    static void enqueuebadtri(
            Mesh m, Behavior b, int enqtri, double minedge, int enqapex, int enqorg, int enqdest) {
        int newbad = m.badtriangles.alloc(enqtri, minedge, enqorg, enqdest, enqapex, -1);
        enqueuebadtriang(m, b, newbad);
    }

    /**
     * Remove a bad triangle record from the front of the highest-priority nonempty queue. The record stays allocated.
     *
     * @param m the mesh
     * @return the slot of the next bad triangle, or -1
     */
    static int dequeuebadtriang(Mesh m) {
        // If no queues are nonempty, return -1.
        if (m.firstnonemptyq < 0) {
            return -1;
        }
        int q = m.firstnonemptyq;
        // Find the first triangle of the highest-priority queue.
        int result = m.queuefront[q];
        if (result == -1) {
            return -1;
        }
        // Remove the triangle from the queue.
        m.queuefront[q] = m.badtriangles.nexttriang[result];
        // If this queue is now empty, note the new highest-priority nonempty queue.
        if (result == m.queuetail[q]) {
            m.firstnonemptyq = m.nextnonemptyq[q];
        }
        return result;
    }

    /**
     * Is the apex inside the diametral lens of the subsegment from {@code eorg} to {@code edest}?
     * <p>
     * A dot product of two sides of the triangle is used to check whether the angle at the apex is greater than
     * (180 - 2 {@code minangle}) degrees.
     */
    private static boolean inlens(
            Behavior b, double eorgx, double eorgy, double edestx, double edesty, double eapexx, double eapexy) {
        double dotproduct = (eorgx - eapexx) * (edestx - eapexx) + (eorgy - eapexy) * (edesty - eapexy);
        return dotproduct < 0.0
                && dotproduct * dotproduct
                        >= (2.0 * b.goodangle() - 1.0)
                                * (2.0 * b.goodangle() - 1.0)
                                * ((eorgx - eapexx) * (eorgx - eapexx) + (eorgy - eapexy) * (eorgy - eapexy))
                                * ((edestx - eapexx) * (edestx - eapexx) + (edesty - eapexy) * (edesty - eapexy));
    }

    /**
     * Check a subsegment to see if it is encroached; add it to the list if it is.
     * <p>
     * A subsegment is encroached if there is a vertex in its diametral lens. The lens is just big enough to enclose
     * two isosceles triangles whose bases are the subsegment and whose base angles equal {@code b.minangle()}.
     *
     * @param m the mesh
     * @param b the switches
     * @param testsubseg the subsegment, an encoded osub
     * @return nonzero if the subsegment is encroached: bit 0 for the triangle on the handle's side, bit 1 for the
     *     triangle on the other side
     */
    static int checkseg4encroach(Mesh m, Behavior b, int testsubseg) {
        int encroached = 0;
        int sides = 0;

        int eorg = m.sorg(testsubseg);
        int edest = m.sdest(testsubseg);
        // Check one neighbor of the subsegment.
        int neighbortri = m.stpivot(testsubseg);
        // Does the neighbor exist, or is this a boundary edge?
        if (Mesh.tri(neighbortri) != Mesh.DUMMYTRI) {
            sides++;
            // Find a vertex opposite this subsegment.
            int eapex = m.apex(neighbortri);
            if (inlens(b, m.x(eorg), m.y(eorg), m.x(edest), m.y(edest), m.x(eapex), m.y(eapex))) {
                encroached = 1;
            }
        }
        // Check the other neighbor of the subsegment.
        int testsym = Mesh.ssym(testsubseg);
        neighbortri = m.stpivot(testsym);
        // Does the neighbor exist, or is this a boundary edge?
        if (Mesh.tri(neighbortri) != Mesh.DUMMYTRI) {
            sides++;
            // Find the other vertex opposite this subsegment.
            int eapex = m.apex(neighbortri);
            if (inlens(b, m.x(eorg), m.y(eorg), m.x(edest), m.y(edest), m.x(eapex), m.y(eapex))) {
                encroached += 2;
            }
        }

        if (encroached != 0 && (b.nobisect() == 0 || (b.nobisect() == 1 && sides == 2))) {
            // Add the subsegment to the list of encroached subsegments. Be sure to get the orientation right.
            if (encroached == 1) {
                m.badsubsegs.alloc(testsubseg, eorg, edest);
            } else {
                m.badsubsegs.alloc(testsym, edest, eorg);
            }
        }

        return encroached;
    }

    /**
     * Test a triangle for quality and size.
     * <p>
     * Tests a triangle to see if it satisfies the minimum angle condition and the maximum area condition. Triangles
     * that aren't up to spec are added to the bad triangle queue.
     *
     * @param m the mesh
     * @param b the switches
     * @param testtri the triangle, an encoded otri
     */
    static void testtriangle(Mesh m, Behavior b, int testtri) {
        int torg = m.org(testtri);
        int tdest = m.dest(testtri);
        int tapex = m.apex(testtri);
        double ox = m.x(torg);
        double oy = m.y(torg);
        double dx = m.x(tdest);
        double dy = m.y(tdest);
        double ax = m.x(tapex);
        double ay = m.y(tapex);
        double dxod = ox - dx;
        double dyod = oy - dy;
        double dxda = dx - ax;
        double dyda = dy - ay;
        double dxao = ax - ox;
        double dyao = ay - oy;
        double dxod2 = dxod * dxod;
        double dyod2 = dyod * dyod;
        double dxda2 = dxda * dxda;
        double dyda2 = dyda * dyda;
        double dxao2 = dxao * dxao;
        double dyao2 = dyao * dyao;
        // Find the lengths of the triangle's three edges.
        double apexlen = dxod2 + dyod2;
        double orglen = dxda2 + dyda2;
        double destlen = dxao2 + dyao2;

        // Which edge is shortest: the one opposite the apex (0), the origin (1), or the destination (2)? Which it is
        // cannot be predicted, so the original's three-way branch is done here by looking things up. The edges, each
        // with the square of its length, are in that order.
        int shortest = apexlen < orglen && apexlen < destlen ? 0 : 2 - (orglen < destlen ? 1 : 0);
        double minedge = select(shortest, apexlen, orglen, destlen);
        // Find the square of the cosine of the angle opposite the shortest edge, which the other two edges make.
        int first = FIRSTOTHER[shortest];
        int second = SECONDOTHER[shortest];
        double x1 = select(first, dxod, dxda, dxao);
        double y1 = select(first, dyod, dyda, dyao);
        double length1 = select(first, apexlen, orglen, destlen);
        double x2 = select(second, dxod, dxda, dxao);
        double y2 = select(second, dyod, dyda, dyao);
        double length2 = select(second, apexlen, orglen, destlen);
        double angle = x1 * x2 + y1 * y2;
        angle = angle * angle / (length1 * length2);

        if (b.vararea() || b.fixedarea()) {
            // Check whether the area is larger than permitted.
            double area = 0.5 * (dxod * dyda - dyod * dxda);
            if (b.fixedarea() && area > b.maxarea()) {
                // Add this triangle to the list of bad triangles.
                enqueuebadtri(m, b, testtri, minedge, tapex, torg, tdest);
                return;
            }

            // Nonpositive area constraints are treated as unconstrained.
            if (b.vararea() && area > m.areabound(testtri) && m.areabound(testtri) > 0.0) {
                // Add this triangle to the list of bad triangles.
                enqueuebadtri(m, b, testtri, minedge, tapex, torg, tdest);
                return;
            }
        }

        // Check whether the angle is smaller than permitted.
        if (angle > b.goodangle()) {
            // Use the rules of Miller, Pav, and Walkington to decide that certain triangles should not be split, even
            // if they have bad angles. A skinny triangle is not split if its shortest edge subtends a small input
            // angle, and both endpoints of the edge lie on a concentric circular shell. For convenience, I make a
            // small adjustment to that rule: I check if the endpoints of the edge both lie in segment interiors,
            // equidistant from the apex where the two segments meet.
            // First, check if both points lie in segment interiors.
            // The shortest edge runs from `base1` to `base2`, and is the edge that `tri1` is a handle on. The corners
            // in order are torg, tdest, tapex, torg.
            int base1 = select(shortest, torg, tdest, tapex);
            int base2 = select(shortest, tdest, tapex, torg);
            if (m.vertextype(base1) == Mesh.SEGMENTVERTEX && m.vertextype(base2) == Mesh.SEGMENTVERTEX) {
                int tri1 = select(shortest, testtri, Mesh.lnext(testtri), Mesh.lprev(testtri));
                // Check if both points lie in a common segment. If they do, the skinny triangle is enqueued to be split
                // as usual.
                int testsub = m.tspivot(tri1);
                if (Mesh.ss(testsub) == Mesh.DUMMYSUB) {
                    // No common segment. Find a subsegment that contains `torg`.
                    int tri2 = tri1;
                    while (true) {
                        tri1 = m.oprev(tri1);
                        testsub = m.tspivot(tri1);
                        if (Mesh.ss(testsub) != Mesh.DUMMYSUB) {
                            break;
                        }
                    }
                    // Find the endpoints of the containing segment.
                    int org1 = m.segorg(testsub);
                    int dest1 = m.segdest(testsub);
                    // Find a subsegment that contains `tdest`.
                    while (true) {
                        tri2 = m.dnext(tri2);
                        testsub = m.tspivot(tri2);
                        if (Mesh.ss(testsub) != Mesh.DUMMYSUB) {
                            break;
                        }
                    }
                    // Find the endpoints of the containing segment.
                    int org2 = m.segorg(testsub);
                    int dest2 = m.segdest(testsub);
                    // Check if the two containing segments have an endpoint in common.
                    int joinvertex;
                    if (m.x(dest1) == m.x(org2) && m.y(dest1) == m.y(org2)) {
                        joinvertex = dest1;
                    } else if (m.x(org1) == m.x(dest2) && m.y(org1) == m.y(dest2)) {
                        joinvertex = org1;
                    } else {
                        joinvertex = Mesh.NONE;
                    }
                    if (joinvertex != Mesh.NONE) {
                        // Compute the distance from the common endpoint (of the two segments) to each of the
                        // endpoints of the shortest edge.
                        double jx = m.x(joinvertex);
                        double jy = m.y(joinvertex);
                        double b1x = m.x(base1);
                        double b1y = m.y(base1);
                        double b2x = m.x(base2);
                        double b2y = m.y(base2);
                        double dist1 = (b1x - jx) * (b1x - jx) + (b1y - jy) * (b1y - jy);
                        double dist2 = (b2x - jx) * (b2x - jx) + (b2y - jy) * (b2y - jy);
                        // If the two distances are equal, don't split the triangle.
                        if (dist1 < 1.001 * dist2 && dist1 > 0.999 * dist2) {
                            // Return now to avoid enqueueing the bad triangle.
                            return;
                        }
                    }
                }
            }

            // Add this triangle to the list of bad triangles.
            enqueuebadtri(m, b, testtri, minedge, tapex, torg, tdest);
        }
    }

    /** Element {@code k} (0 to 2) of {@code {e0, e1, e2}}: the Rust's array lookup, without the array. */
    private static double select(int k, double e0, double e1, double e2) {
        return switch (k) {
            case 0 -> e0;
            case 1 -> e1;
            default -> e2;
        };
    }

    /** Element {@code k} (0 to 2) of {@code {e0, e1, e2}}: the Rust's array lookup, without the array. */
    private static int select(int k, int e0, int e1, int e2) {
        return switch (k) {
            case 0 -> e0;
            case 1 -> e1;
            default -> e2;
        };
    }
}
