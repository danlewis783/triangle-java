package com.example.placeholder.triangle.impl.java25;

/** Point location (locate.rs of the Rust port). */
final class Locate {

    private Locate() {}

    /** Where a point is: in a triangle, on an edge, on a vertex, or outside the mesh ({@code enum locateresult}). */
    enum LocateResult {
        INTRIANGLE,
        ONEDGE,
        ONVERTEX,
        OUTSIDE
    }

    /**
     * The result of a point location.
     *
     * @param result where the point is
     * @param otri the encoded otri that the result describes the point's place by
     */
    record Located(LocateResult result, int otri) {}

    /**
     * Construct a mapping from vertices to triangles to improve the speed of point location for segment insertion.
     * <p>
     * Traverses all the triangles, and provides each corner of each triangle with a pointer to that triangle. Of
     * course, pointers will be overwritten by other pointers because (almost) each vertex is a corner of several
     * triangles, but in the end every vertex will point to some triangle that contains it.
     */
    static void makevertexmap(Mesh m, Behavior b) {
        m.triangles.traversalinit();
        int tri = m.triangletraverse();
        while (tri != -1) {
            // Check all three vertices of the triangle.
            for (int orient = 0; orient < 3; orient++) {
                int triangleloop = Mesh.otri(tri, orient);
                int triorg = m.org(triangleloop);
                m.setvertex2tri(triorg, triangleloop);
            }
            tri = m.triangletraverse();
        }
    }

    /**
     * Find a triangle or edge containing a given point.
     * <p>
     * Begins its search from {@code searchtri}. It is important that {@code searchtri} be a handle with the property
     * that the search point is strictly to the left of the edge denoted by {@code searchtri}, or is collinear with that
     * edge and does not intersect that edge. (In particular, the search point should not be the origin or destination
     * of that edge.)
     * <p>
     * These conditions are imposed because {@code preciselocate()} is normally used in one of two situations:
     * <ol>
     * <li>To try to find the location to insert a new point. Normally, we know an edge that the point is strictly to
     * the left of. In Delaunay refinement for quality meshing, that edge is the shortest edge of the triangle whose
     * circumcenter is being inserted.
     * <li>To try to find an existing point. In this case, any edge on the convex hull is a good starting edge. You
     * must screen out the possibility that the vertex sought is an endpoint of the starting edge before you call
     * {@code preciselocate()}.
     * </ol>
     * The result names a triangle that contains the search point.
     * <p>
     * This implementation walks from triangle to triangle, crossing an edge only if the search point is on the other
     * side of the line containing that edge. After entering a triangle, there are two edges by which one can leave
     * that triangle. If both edges are valid (the search point is on the other side of both edges), one of the two is
     * chosen by drawing a line perpendicular to the entry edge (whose endpoints are {@code forg} and {@code fdest})
     * passing through {@code fapex}. Depending on which side of this perpendicular the search point falls on, an exit
     * edge is chosen.
     * <p>
     * The result is {@link LocateResult#ONVERTEX} if the point lies on an existing vertex; its {@code otri} is a handle
     * whose origin is the existing vertex.
     * <p>
     * It is {@link LocateResult#ONEDGE} if the point lies on a mesh edge; its {@code otri} is a handle whose primary
     * edge is the edge on which the point lies.
     * <p>
     * It is {@link LocateResult#INTRIANGLE} if the point lies strictly within a triangle; its {@code otri} is a handle
     * on the triangle that contains the point.
     * <p>
     * It is {@link LocateResult#OUTSIDE} if the point lies outside the mesh; its {@code otri} is a handle whose primary
     * edge the point is to the right of. This might occur when the circumcenter of a triangle falls just slightly
     * outside the mesh due to floating-point roundoff error. It also occurs when seeking a hole or region point that a
     * foolish user has placed outside the mesh.
     * <p>
     * If {@code stopatsubsegment} is set, the search will stop if it tries to walk through a subsegment, and will
     * return {@link LocateResult#OUTSIDE}.
     * <p>
     * WARNING: This routine is designed for convex triangulations, and will not generally work after the holes and
     * concavities have been carved. However, it can still be used to find the circumcenter of a triangle, as long as
     * the search is begun from the triangle in question.
     *
     * @param searchtri the encoded otri to start from
     */
    static Located preciselocate(
            Mesh m, Behavior b, double searchx, double searchy, int searchtri, boolean stopatsubsegment) {
        var tri = searchtri;
        // Where are we?
        int v = m.org(tri);
        double forgx = m.x(v);
        double forgy = m.y(v);
        v = m.dest(tri);
        double fdestx = m.x(v);
        double fdesty = m.y(v);
        v = m.apex(tri);
        double fapexx = m.x(v);
        double fapexy = m.y(v);
        while (true) {
            // Check whether the apex is the point we seek.
            if (fapexx == searchx && fapexy == searchy) {
                return new Located(LocateResult.ONVERTEX, Mesh.lprev(tri));
            }
            // Does the point lie on the other side of the line defined by the triangle edge opposite the triangle's
            // destination?
            double destorient = Predicates.counterclockwise(b, forgx, forgy, fapexx, fapexy, searchx, searchy);
            // Does the point lie on the other side of the line defined by the triangle edge opposite the triangle's
            // origin?
            double orgorient = Predicates.counterclockwise(b, fapexx, fapexy, fdestx, fdesty, searchx, searchy);
            boolean moveleft;
            if (destorient > 0.0) {
                if (orgorient > 0.0) {
                    // Move left if the inner product of (fapex - searchpoint) and (fdest - forg) is positive. This is
                    // equivalent to drawing a line perpendicular to the line (forg, fdest) and passing through
                    // `fapex`, and determining which side of this line `searchpoint` falls on.
                    moveleft = (fapexx - searchx) * (fdestx - forgx) + (fapexy - searchy) * (fdesty - forgy) > 0.0;
                } else {
                    moveleft = true;
                }
            } else if (orgorient > 0.0) {
                moveleft = false;
            } else {
                // The point we seek must be on the boundary of or inside this triangle.
                if (destorient == 0.0) {
                    return new Located(LocateResult.ONEDGE, Mesh.lprev(tri));
                }
                if (orgorient == 0.0) {
                    return new Located(LocateResult.ONEDGE, Mesh.lnext(tri));
                }
                return new Located(LocateResult.INTRIANGLE, tri);
            }

            // Move to another triangle. Leave a trace `backtracktri` in case floating-point roundoff or some such
            // bogey causes us to walk off a boundary of the triangulation.
            int backtracktri;
            if (moveleft) {
                backtracktri = Mesh.lprev(tri);
                fdestx = fapexx;
                fdesty = fapexy;
            } else {
                backtracktri = Mesh.lnext(tri);
                forgx = fapexx;
                forgy = fapexy;
            }
            tri = m.sym(backtracktri);

            if (m.checksegments && stopatsubsegment) {
                // Check for walking through a subsegment.
                int checkedge = m.tspivot(backtracktri);
                if (Mesh.ss(checkedge) != Mesh.DUMMYSUB) {
                    // Go back to the last triangle.
                    return new Located(LocateResult.OUTSIDE, backtracktri);
                }
            }
            // Check for walking right out of the triangulation.
            if (Mesh.tri(tri) == Mesh.DUMMYTRI) {
                // Go back to the last triangle.
                return new Located(LocateResult.OUTSIDE, backtracktri);
            }

            v = m.apex(tri);
            fapexx = m.x(v);
            fapexy = m.y(v);
        }
    }

    /** The squared distance between two points, as {@code locate()} computes it. */
    private static double distance2(double searchx, double searchy, double torgx, double torgy) {
        return (searchx - torgx) * (searchx - torgx) + (searchy - torgy) * (searchy - torgy);
    }

    /**
     * Find a triangle or edge containing a given point.
     * <p>
     * Searching begins from one of: the input {@code searchtri}, a recently encountered triangle {@code recenttri}, or
     * from a triangle chosen from a random sample. The choice is made by determining which triangle's origin is
     * closest to the point we are searching for. Normally, {@code searchtri} should be a handle on the convex hull of
     * the triangulation.
     * <p>
     * Details on the random sampling method can be found in the Mucke, Saias, and Zhu paper cited in the header of the
     * original code.
     * <p>
     * The result names a triangle that contains the search point, and has the same meaning as for
     * {@link #preciselocate}.
     * <p>
     * WARNING: This routine is designed for convex triangulations, and will not generally work after the holes and
     * concavities have been carved.
     *
     * @param searchtri the encoded otri to start from
     */
    static Located locate(Mesh m, Behavior b, double searchx, double searchy, int searchtri) {
        var best = searchtri;
        // Record the distance from the suggested starting triangle to the point we seek.
        int v = m.org(best);
        double torgx = m.x(v);
        double torgy = m.y(v);
        double searchdist = distance2(searchx, searchy, torgx, torgy);

        // If a recently encountered triangle has been recorded and has not been deallocated, test it as a good
        // starting point.
        int recenttri = m.recenttri;
        if (recenttri != -1 && !m.deadtri(Mesh.tri(recenttri))) {
            v = m.org(recenttri);
            torgx = m.x(v);
            torgy = m.y(v);
            if (torgx == searchx && torgy == searchy) {
                return new Located(LocateResult.ONVERTEX, recenttri);
            }
            double dist = distance2(searchx, searchy, torgx, torgy);
            if (dist < searchdist) {
                best = recenttri;
                searchdist = dist;
            }
        }

        // The number of random samples taken is proportional to the cube root of the number of triangles in the
        // mesh. The next bit of code assumes that the number of triangles increases monotonically (or at least
        // doesn't decrease enough to matter).
        long items = m.triangles.items;
        while (Mesh.SAMPLEFACTOR * m.samples * m.samples * m.samples < items) {
            m.samples++;
        }

        // The C pool hands out triangles from a first block of `trianglesfirstblock` slots and then from blocks of
        // TRIPERBLOCK slots. Slot `k` of the pool is arena index `base + k`.
        long maxitems = m.triangles.maxitems();
        long itemsfirstblock = m.trianglesfirstblock;
        // We'll draw ceiling(samples * TRIPERBLOCK / maxitems) random samples from each block of triangles (except
        // the first)--until we meet the sample quota. The ceiling means that blocks at the end might be neglected,
        // but I don't care.
        long samplesperblock = (m.samples * Mesh.TRIPERBLOCK - 1) / maxitems + 1;
        // We'll draw ceiling(samples * itemsfirstblock / maxitems) random samples from the first block of
        // triangles.
        long samplesleft = (m.samples * itemsfirstblock - 1) / maxitems + 1;
        long totalsamplesleft = m.samples;
        long population = itemsfirstblock;
        long totalpopulation = maxitems;
        long blockstart = m.triangles.base();
        while (totalsamplesleft > 0) {
            // If we're in the last block, `population` needs to be corrected.
            if (population > totalpopulation) {
                population = totalpopulation;
            }

            // Choose `samplesleft` randomly sampled triangles in this block.
            do {
                long slot = blockstart + m.randomnation((int) population);
                int sampletri = Mesh.otri((int) slot, 0);
                if (!m.deadtri(Mesh.tri(sampletri))) {
                    v = m.org(sampletri);
                    torgx = m.x(v);
                    torgy = m.y(v);
                    double dist = distance2(searchx, searchy, torgx, torgy);
                    if (dist < searchdist) {
                        best = sampletri;
                        searchdist = dist;
                    }
                }

                samplesleft--;
                totalsamplesleft--;
            } while (samplesleft > 0 && totalsamplesleft > 0);

            if (totalsamplesleft > 0) {
                blockstart += blockstart == m.triangles.base() ? itemsfirstblock : Mesh.TRIPERBLOCK;
                samplesleft = samplesperblock;
                totalpopulation -= population;
                population = Mesh.TRIPERBLOCK;
            }
        }

        // Where are we?
        var tri = best;
        v = m.org(tri);
        torgx = m.x(v);
        torgy = m.y(v);
        v = m.dest(tri);
        double tdestx = m.x(v);
        double tdesty = m.y(v);
        // Check the starting triangle's vertices.
        if (torgx == searchx && torgy == searchy) {
            return new Located(LocateResult.ONVERTEX, tri);
        }
        if (tdestx == searchx && tdesty == searchy) {
            return new Located(LocateResult.ONVERTEX, Mesh.lnext(tri));
        }
        // Orient `searchtri` to fit the preconditions of calling preciselocate().
        double ahead = Predicates.counterclockwise(b, torgx, torgy, tdestx, tdesty, searchx, searchy);
        if (ahead < 0.0) {
            // Turn around so that `searchpoint` is to the left of the edge specified by `searchtri`.
            best = m.sym(tri);
        } else if (ahead == 0.0) {
            // Check if `searchpoint` is between `torg` and `tdest`.
            if ((torgx < searchx) == (searchx < tdestx) && (torgy < searchy) == (searchy < tdesty)) {
                return new Located(LocateResult.ONEDGE, tri);
            }
        }
        return preciselocate(m, b, searchx, searchy, best, false);
    }
}
