package com.example.placeholder.triangle.impl.ffm;

import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static java.lang.foreign.MemoryLayout.paddingLayout;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.StructLayout;

/**
 * The layout of C {@code struct triangulateio} from triangle.h, which is the same in C original, C light, and Rust, and
 * the offsets of its fields. The padding is that of a 64-bit platform, where a pointer takes eight bytes and an
 * {@code int} four. Array fields point to {@code double} ({@code REAL}) or {@code int} elements.
 */
final class TriangulateIo {

    /** {@code struct triangulateio}. */
    static final StructLayout LAYOUT = MemoryLayout.structLayout(
            ADDRESS.withName("pointlist"),
            ADDRESS.withName("pointattributelist"),
            ADDRESS.withName("pointmarkerlist"),
            JAVA_INT.withName("numberofpoints"),
            JAVA_INT.withName("numberofpointattributes"),
            ADDRESS.withName("trianglelist"),
            ADDRESS.withName("triangleattributelist"),
            ADDRESS.withName("trianglearealist"),
            ADDRESS.withName("neighborlist"),
            JAVA_INT.withName("numberoftriangles"),
            JAVA_INT.withName("numberofcorners"),
            JAVA_INT.withName("numberoftriangleattributes"),
            paddingLayout(4),
            ADDRESS.withName("segmentlist"),
            ADDRESS.withName("segmentmarkerlist"),
            JAVA_INT.withName("numberofsegments"),
            paddingLayout(4),
            ADDRESS.withName("holelist"),
            JAVA_INT.withName("numberofholes"),
            paddingLayout(4),
            ADDRESS.withName("regionlist"),
            JAVA_INT.withName("numberofregions"),
            paddingLayout(4),
            ADDRESS.withName("edgelist"),
            ADDRESS.withName("edgemarkerlist"),
            ADDRESS.withName("normlist"),
            JAVA_INT.withName("numberofedges"),
            paddingLayout(4));

    static final long POINTLIST = offset("pointlist");
    static final long POINTATTRIBUTELIST = offset("pointattributelist");
    static final long POINTMARKERLIST = offset("pointmarkerlist");
    static final long NUMBEROFPOINTS = offset("numberofpoints");
    static final long TRIANGLELIST = offset("trianglelist");
    static final long TRIANGLEATTRIBUTELIST = offset("triangleattributelist");
    static final long NEIGHBORLIST = offset("neighborlist");
    static final long NUMBEROFTRIANGLES = offset("numberoftriangles");
    static final long NUMBEROFCORNERS = offset("numberofcorners");
    static final long NUMBEROFTRIANGLEATTRIBUTES = offset("numberoftriangleattributes");
    static final long SEGMENTLIST = offset("segmentlist");
    static final long SEGMENTMARKERLIST = offset("segmentmarkerlist");
    static final long NUMBEROFSEGMENTS = offset("numberofsegments");
    static final long HOLELIST = offset("holelist");
    static final long NUMBEROFHOLES = offset("numberofholes");
    static final long REGIONLIST = offset("regionlist");
    static final long NUMBEROFREGIONS = offset("numberofregions");
    static final long EDGELIST = offset("edgelist");
    static final long EDGEMARKERLIST = offset("edgemarkerlist");

    /**
     * The arrays Triangle allocates in an output structure, which {@code trifree} frees. {@code holelist} and
     * {@code regionlist} are not among them: Triangle copies their pointers from the input.
     */
    static final long[] ALLOCATED = {
        POINTLIST, POINTATTRIBUTELIST, POINTMARKERLIST, TRIANGLELIST, TRIANGLEATTRIBUTELIST, NEIGHBORLIST,
        SEGMENTLIST, SEGMENTMARKERLIST, EDGELIST, EDGEMARKERLIST,
    };

    private TriangulateIo() {}

    private static long offset(String field) {
        return LAYOUT.byteOffset(groupElement(field));
    }
}
