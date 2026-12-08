package com.example.placeholder.triangle.impl.java;

/**
 * Hole carving (carve.rs of the Rust port): carving out holes and concavities, and spreading regional attributes and
 * area constraints.
 */
final class Carve {

    private Carve() {}

    /**
     * Virally infect all of the triangles of the convex hull that are not protected by subsegments. Where there are
     * subsegments, set boundary markers as appropriate.
     */
    private static void infecthull(Mesh m) {
        // Find a triangle handle on the hull.
        int hulltri = Mesh.otri(Mesh.DUMMYTRI, 0);
        hulltri = m.sym(hulltri);
        // Remember where we started so we know when to stop.
        int starttri = hulltri;
        // Go once counterclockwise around the convex hull.
        do {
            // Ignore triangles that are already infected.
            if (!m.infected(hulltri)) {
                // Is the triangle protected by a subsegment?
                int hullsubseg = m.tspivot(hulltri);
                if (Mesh.ss(hullsubseg) == Mesh.DUMMYSUB) {
                    // The triangle is not protected; infect it.
                    if (!m.infected(hulltri)) {
                        m.infect(hulltri);
                        m.viri.alloc(Mesh.tri(hulltri));
                    }
                } else if (m.mark(hullsubseg) == 0) {
                    // The triangle is protected; set boundary markers if appropriate.
                    m.setmark(hullsubseg, 1);
                    int horg = m.org(hulltri);
                    int hdest = m.dest(hulltri);
                    if (m.vertexmark(horg) == 0) {
                        m.setvertexmark(horg, 1);
                    }
                    if (m.vertexmark(hdest) == 0) {
                        m.setvertexmark(hdest, 1);
                    }
                }
            }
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
     * Spread the virus from all infected triangles to any neighbors not protected by subsegments. Delete all infected
     * triangles.
     * <p>
     * This is the procedure that actually creates holes and concavities.
     * <p>
     * This procedure operates in two phases. The first phase identifies all the triangles that will die, and marks
     * them as infected. They are marked to ensure that each triangle is added to the virus pool only once, so the
     * procedure will terminate.
     * <p>
     * The second phase actually eliminates the infected triangles. It also eliminates orphaned vertices.
     */
    private static void plague(Mesh m) {
        // Loop through all the infected triangles, spreading the virus to their neighbors, then to their neighbors'
        // neighbors.
        m.viri.traversalinit();
        int virusloop;
        while ((virusloop = m.viri.traverse()) >= 0) {
            int testtri = Mesh.otri(m.viri.get(virusloop), 0);
            // A triangle is marked as infected by messing with one of its pointers to subsegments, setting it to an
            // illegal value. Hence, we have to temporarily uninfect this triangle so that we can examine its adjacent
            // subsegments.
            m.uninfect(testtri);
            // Check each of the triangle's three neighbors.
            for (int orient = 0; orient < 3; orient++) {
                testtri = Mesh.otri(Mesh.tri(testtri), orient);
                // Find the neighbor.
                int neighbor = m.sym(testtri);
                // Check for a subsegment between the triangle and its neighbor.
                int neighborsubseg = m.tspivot(testtri);
                // Check if the neighbor is nonexistent or already infected.
                if (Mesh.tri(neighbor) == Mesh.DUMMYTRI || m.infected(neighbor)) {
                    if (Mesh.ss(neighborsubseg) != Mesh.DUMMYSUB) {
                        // There is a subsegment separating the triangle from its neighbor, but both triangles are
                        // dying, so the subsegment dies too.
                        m.subsegdealloc(Mesh.ss(neighborsubseg));
                        if (Mesh.tri(neighbor) != Mesh.DUMMYTRI) {
                            // Make sure the subsegment doesn't get deallocated again later when the infected neighbor
                            // is visited.
                            m.uninfect(neighbor);
                            m.tsdissolve(neighbor);
                            m.infect(neighbor);
                        }
                    }
                } else if (Mesh.ss(neighborsubseg) == Mesh.DUMMYSUB) {
                    // The neighbor exists and is not infected. There is no subsegment protecting the neighbor, so the
                    // neighbor becomes infected.
                    m.infect(neighbor);
                    // Ensure that the neighbor's neighbors will be infected.
                    m.viri.alloc(Mesh.tri(neighbor));
                } else {
                    // The neighbor is protected by a subsegment. Remove this triangle from the subsegment.
                    m.stdissolve(neighborsubseg);
                    // The subsegment becomes a boundary. Set markers accordingly.
                    if (m.mark(neighborsubseg) == 0) {
                        m.setmark(neighborsubseg, 1);
                    }
                    int norg = m.org(neighbor);
                    int ndest = m.dest(neighbor);
                    if (m.vertexmark(norg) == 0) {
                        m.setvertexmark(norg, 1);
                    }
                    if (m.vertexmark(ndest) == 0) {
                        m.setvertexmark(ndest, 1);
                    }
                }
            }
            // Remark the triangle as infected, so it doesn't get added to the virus pool again.
            m.infect(testtri);
        }

        m.viri.traversalinit();
        while ((virusloop = m.viri.traverse()) >= 0) {
            int testtri = Mesh.otri(m.viri.get(virusloop), 0);

            // Check each of the three corners of the triangle for elimination. This is done by walking around each
            // vertex, checking if it is still connected to at least one live triangle.
            for (int orient = 0; orient < 3; orient++) {
                testtri = Mesh.otri(Mesh.tri(testtri), orient);
                int testvertex = m.org(testtri);
                // Check if the vertex has already been tested.
                if (testvertex != Mesh.NONE) {
                    boolean killorg = true;
                    // Mark the corner of the triangle as having been tested.
                    m.setorg(testtri, Mesh.NONE);
                    // Walk counterclockwise about the vertex.
                    int neighbor = m.onext(testtri);
                    // Stop upon reaching a boundary or the starting triangle.
                    while (Mesh.tri(neighbor) != Mesh.DUMMYTRI && neighbor != testtri) {
                        if (m.infected(neighbor)) {
                            // Mark the corner of this triangle as having been tested.
                            m.setorg(neighbor, Mesh.NONE);
                        } else {
                            // A live triangle. The vertex survives.
                            killorg = false;
                        }
                        // Walk counterclockwise about the vertex.
                        neighbor = m.onext(neighbor);
                    }
                    // If we reached a boundary, we must walk clockwise as well.
                    if (Mesh.tri(neighbor) == Mesh.DUMMYTRI) {
                        // Walk clockwise about the vertex.
                        neighbor = m.oprev(testtri);
                        // Stop upon reaching a boundary.
                        while (Mesh.tri(neighbor) != Mesh.DUMMYTRI) {
                            if (m.infected(neighbor)) {
                                // Mark the corner of this triangle as having been tested.
                                m.setorg(neighbor, Mesh.NONE);
                            } else {
                                // A live triangle. The vertex survives.
                                killorg = false;
                            }
                            // Walk clockwise about the vertex.
                            neighbor = m.oprev(neighbor);
                        }
                    }
                    if (killorg) {
                        m.setvertextype(testvertex, Mesh.UNDEADVERTEX);
                        m.undeads++;
                    }
                }
            }

            // Record changes in the number of boundary edges, and disconnect dead triangles from their neighbors.
            for (int orient = 0; orient < 3; orient++) {
                testtri = Mesh.otri(Mesh.tri(testtri), orient);
                int neighbor = m.sym(testtri);
                if (Mesh.tri(neighbor) == Mesh.DUMMYTRI) {
                    // There is no neighboring triangle on this edge, so this edge is a boundary edge. This triangle is
                    // being deleted, so this boundary edge is deleted.
                    m.hullsize--;
                } else {
                    // Disconnect the triangle from its neighbor.
                    m.dissolve(neighbor);
                    // There is a neighboring triangle on this edge, so this edge becomes a boundary edge when this
                    // triangle is deleted.
                    m.hullsize++;
                }
            }
            // Return the dead triangle to the pool of triangles.
            m.triangledealloc(Mesh.tri(testtri));
        }
        // Empty the virus pool.
        m.viri.restart();
    }

    /**
     * Spread regional attributes and/or area constraints (from a .poly file) throughout the mesh.
     * <p>
     * This procedure operates in two phases. The first phase spreads an attribute and/or an area constraint through a
     * (segment-bounded) region. The triangles are marked to ensure that each triangle is added to the virus pool only
     * once, so the procedure will terminate.
     * <p>
     * The second phase uninfects all infected triangles, returning them to normal.
     */
    private static void regionplague(Mesh m, Behavior b, double attribute, double area) {
        // Loop through all the infected triangles, spreading the attribute and/or area constraint to their neighbors,
        // then to their neighbors' neighbors.
        m.viri.traversalinit();
        int virusloop;
        while ((virusloop = m.viri.traverse()) >= 0) {
            int testtri = Mesh.otri(m.viri.get(virusloop), 0);
            // A triangle is marked as infected by messing with one of its pointers to subsegments, setting it to an
            // illegal value. Hence, we have to temporarily uninfect this triangle so that we can examine its adjacent
            // subsegments.
            m.uninfect(testtri);
            if (b.regionattrib) {
                // Set an attribute.
                m.setelemattribute(testtri, m.eextras, attribute);
            }
            if (b.vararea) {
                // Set an area constraint.
                m.setareabound(testtri, area);
            }
            // Check each of the triangle's three neighbors.
            for (int orient = 0; orient < 3; orient++) {
                testtri = Mesh.otri(Mesh.tri(testtri), orient);
                // Find the neighbor.
                int neighbor = m.sym(testtri);
                // Check for a subsegment between the triangle and its neighbor.
                int neighborsubseg = m.tspivot(testtri);
                // Make sure the neighbor exists, is not already infected, and isn't protected by a subsegment.
                if (Mesh.tri(neighbor) != Mesh.DUMMYTRI && !m.infected(neighbor)
                        && Mesh.ss(neighborsubseg) == Mesh.DUMMYSUB) {
                    // Infect the neighbor.
                    m.infect(neighbor);
                    // Ensure that the neighbor's neighbors will be infected.
                    m.viri.alloc(Mesh.tri(neighbor));
                }
            }
            // Remark the triangle as infected, so it doesn't get added to the virus pool again.
            m.infect(testtri);
        }

        // Uninfect all triangles.
        m.viri.traversalinit();
        while ((virusloop = m.viri.traverse()) >= 0) {
            int testtri = Mesh.otri(m.viri.get(virusloop), 0);
            m.uninfect(testtri);
        }
        // Empty the virus pool.
        m.viri.restart();
    }

    /**
     * Find the holes and infect them. Find the area constraints and infect them. Infect the convex hull. Spread the
     * infection and kill triangles. Spread the area constraints.
     * <p>
     * {@code holelist} holds two coordinates per hole. {@code regionlist} holds four numbers per region: x, y,
     * attribute, maximum area. Every array holds exactly its items.
     */
    static void carveholes(Mesh m, Behavior b, double[] holelist, double[] regionlist) {
        int holes = holelist.length / 2;
        int regions = regionlist.length / 4;

        if (!(b.quiet || (b.noholes && b.convex))) {
            System.out.println("Removing unwanted triangles.");
        }

        // Storage for the triangles in which region points fall.
        int[] regiontris = new int[regions];
        // Scratch for point location's searchtri.
        int[] holder = new int[1];

        if ((holes > 0 && !b.noholes) || !b.convex || regions > 0) {
            // Initialize a pool of viri to be used for holes, concavities, regional attributes, and/or regional area
            // constraints.
            m.viri = new Mesh.IntPool();
        }

        if (!b.convex) {
            // Mark as infected any unprotected triangles on the boundary. This is one way by which concavities are
            // created.
            infecthull(m);
        }

        if (holes > 0 && !b.noholes) {
            // Infect each triangle in which a hole lies.
            int i = 0;
            while (i < 2 * holes) {
                // Ignore holes that aren't within the bounds of the mesh.
                if (holelist[i] >= m.xmin
                        && holelist[i] <= m.xmax
                        && holelist[i + 1] >= m.ymin
                        && holelist[i + 1] <= m.ymax) {
                    double holex = holelist[i];
                    double holey = holelist[i + 1];
                    // Start searching from some triangle on the outer boundary.
                    int searchtri = Mesh.otri(Mesh.DUMMYTRI, 0);
                    searchtri = m.sym(searchtri);
                    // Ensure that the hole is to the left of this boundary edge; otherwise, locate() will falsely
                    // report that the hole falls within the starting triangle.
                    int searchorg = m.org(searchtri);
                    int searchdest = m.dest(searchtri);
                    if (Predicates.counterclockwise(b, m.x(searchorg), m.y(searchorg), m.x(searchdest),
                            m.y(searchdest), holex, holey) > 0.0) {
                        // Find a triangle that contains the hole.
                        holder[0] = searchtri;
                        int intersect = Locate.locate(m, b, holex, holey, holder);
                        searchtri = holder[0];
                        if (intersect != Locate.OUTSIDE && !m.infected(searchtri)) {
                            // Infect the triangle. This is done by marking the triangle as infected and including the
                            // triangle in the virus pool.
                            m.infect(searchtri);
                            m.viri.alloc(Mesh.tri(searchtri));
                        }
                    }
                }
                i += 2;
            }
        }

        // Now, we have to find all the regions BEFORE we carve the holes, because locate() won't work when the
        // triangulation is no longer convex. (Incidentally, this is the reason why regional attributes and area
        // constraints can't be used when refining a preexisting mesh, which might not be convex; they can only be
        // used with a freshly triangulated PSLG.)
        if (regions > 0) {
            // Find the starting triangle for each region.
            for (int i = 0; i < regions; i++) {
                regiontris[i] = Mesh.otri(Mesh.DUMMYTRI, Mesh.orient(regiontris[i]));
                // Ignore region points that aren't within the bounds of the mesh.
                if (regionlist[4 * i] >= m.xmin
                        && regionlist[4 * i] <= m.xmax
                        && regionlist[4 * i + 1] >= m.ymin
                        && regionlist[4 * i + 1] <= m.ymax) {
                    double regionx = regionlist[4 * i];
                    double regiony = regionlist[4 * i + 1];
                    // Start searching from some triangle on the outer boundary.
                    int searchtri = Mesh.otri(Mesh.DUMMYTRI, 0);
                    searchtri = m.sym(searchtri);
                    // Ensure that the region point is to the left of this boundary edge; otherwise, locate() will
                    // falsely report that the region point falls within the starting triangle.
                    int searchorg = m.org(searchtri);
                    int searchdest = m.dest(searchtri);
                    if (Predicates.counterclockwise(b, m.x(searchorg), m.y(searchorg), m.x(searchdest),
                            m.y(searchdest), regionx, regiony) > 0.0) {
                        // Find a triangle that contains the region point.
                        holder[0] = searchtri;
                        int intersect = Locate.locate(m, b, regionx, regiony, holder);
                        searchtri = holder[0];
                        if (intersect != Locate.OUTSIDE && !m.infected(searchtri)) {
                            // Record the triangle for processing after the holes have been carved.
                            regiontris[i] = searchtri;
                        }
                    }
                }
            }
        }

        if (m.viri.items > 0) {
            // Carve the holes and concavities.
            plague(m);
        }
        // The virus pool should be empty now.

        if (regions > 0) {
            if (!b.quiet) {
                if (b.regionattrib) {
                    if (b.vararea) {
                        System.out.println("Spreading regional attributes and area constraints.");
                    } else {
                        System.out.println("Spreading regional attributes.");
                    }
                } else {
                    System.out.println("Spreading regional area constraints.");
                }
            }
            if (b.regionattrib) {
                // Assign every triangle a regional attribute of zero.
                m.triangles.traversalinit();
                int tri;
                while ((tri = m.triangletraverse()) >= 0) {
                    int triangleloop = Mesh.otri(tri, 0);
                    m.setelemattribute(triangleloop, m.eextras, 0.0);
                }
            }
            for (int i = 0; i < regions; i++) {
                if (Mesh.tri(regiontris[i]) != Mesh.DUMMYTRI) {
                    // Make sure the triangle under consideration still exists. It may have been eaten by the virus.
                    if (!m.deadtri(Mesh.tri(regiontris[i]))) {
                        // Put one triangle in the virus pool.
                        m.infect(regiontris[i]);
                        m.viri.alloc(Mesh.tri(regiontris[i]));
                        // Apply one region's attribute and/or area constraint.
                        regionplague(m, b, regionlist[4 * i + 2], regionlist[4 * i + 3]);
                        // The virus pool should be empty now.
                    }
                }
            }
            if (b.regionattrib) {
                // Note the fact that each triangle has an additional attribute.
                m.eextras++;
            }
        }

        // Free up memory.
        if ((holes > 0 && !b.noholes) || !b.convex || regions > 0) {
            m.viri = new Mesh.IntPool();
        }
    }
}
