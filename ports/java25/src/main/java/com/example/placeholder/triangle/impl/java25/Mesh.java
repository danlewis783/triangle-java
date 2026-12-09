package com.example.placeholder.triangle.impl.java25;

import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Mesh storage and the handle primitives (mesh.rs of the Rust port, {@code struct mesh} and the handle macros of
 * triangle.c).
 * <p>
 * The C original keeps triangles, subsegments, and vertices in block pools and links them with raw pointers whose low
 * bits carry an orientation. Here each kind of record lives in arrays indexed by a slot number, and a link is an
 * {@code int} holding {@code (slot << 2) | orientation}. Handles are passed around in that encoded form: an oriented
 * triangle ({@code otri}) and an oriented subsegment ({@code osub}) are plain {@code int}s, and so is a vertex, which
 * is its slot number, or {@link #NONE} where C has a NULL vertex pointer.
 * <p>
 * The pools reproduce the C pools' behavior exactly, because the output depends on it: a fresh item takes the next
 * slot, a freed item is pushed on a stack and the most recently freed slot is reused first, and a traversal visits
 * slots in increasing order, including items allocated while the traversal is running.
 * <p>
 * Method names follow the C macros ({@code sym}, {@code lnext}, {@code org}, {@code bond}, {@code tspivot}, ...) so
 * the algorithm classes read like the original.
 */
final class Mesh {

    /** Number of triangles the C pool allocates per block. Point location samples block by block. */
    static final int TRIPERBLOCK = 4092;

    /** Used by the point location scheme of Mucke, Saias, and Zhu to size its random sample. */
    static final long SAMPLEFACTOR = 11;

    /** Slot of {@code dummytri}, the triangle that fills "outer space". */
    static final int DUMMYTRI = 0;

    /** Slot of {@code dummysub}, the omnipresent subsegment. */
    static final int DUMMYSUB = 0;

    /** No vertex: a NULL vertex pointer in C. */
    static final int NONE = -1;

    /** {@code plus1mod3[orient]}: read out of a constant, two bits per orientation, so there is no table to load. */
    static int plus1mod3(int orient) {
        return (0b00_10_01 >>> (orient << 1)) & 3;
    }

    /** {@code minus1mod3[orient]}, as {@link #plus1mod3}. */
    static int minus1mod3(int orient) {
        return (0b01_00_10 >>> (orient << 1)) & 3;
    }

    /* Vertex types. A DEADVERTEX has been deleted entirely. An UNDEADVERTEX is not part of the mesh, but is written to
    the output and affects the node numbering unless it is jettisoned. */
    static final byte INPUTVERTEX = 0;
    static final byte SEGMENTVERTEX = 1;
    static final byte FREEVERTEX = 2;
    static final byte DEADVERTEX = 3;
    static final byte UNDEADVERTEX = 4;

    /* What a flip-stack entry undoes. In C the first two are encoded in the prevflip pointer of the bottom entry. */
    /** A vertex inserted inside a triangle, splitting it into three. */
    static final byte TRISECTION = 0;
    /** A vertex inserted on an edge, splitting two triangles into four. */
    static final byte BISECTION = 1;
    /** An edge flip. */
    static final byte FLIP = 2;

    /** Ints per triangle slot in {@link #tri}: three neighbor links, then three corners. */
    static final int TRI_STRIDE = 6;

    /** Offset of the corners in a triangle's links. */
    static final int CORNERS = 3;

    /** The second neighbor link of a dead triangle, which C sets to NULL. No handle has this value. */
    private static final int DEADLINK = -1;

    /** Ints per subsegment slot in {@link #sub}: two neighbor links, four vertices, two triangle links. */
    static final int SUB_STRIDE = 8;

    // ---------------------------------------------------------------------------------------------------------------
    // Pools
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * The allocation, recycling, and traversal order of the C {@code struct memorypool}, for records kept in arrays
     * beside it. When {@code base} is 1, slot 0 holds a sentinel record ({@code dummytri} or {@code dummysub}) that is
     * never allocated, freed, or traversed.
     */
    static sealed class Pool permits IntPool, BadSubsegPool, BadTriangPool {

        /** Number of slots ever handed out, plus the sentinel: {@code slots.len()} in the Rust port. */
        int length;

        /** Number of currently allocated items ({@code items} in C). */
        int items;

        private int[] dead = new int[16];
        private int deadCount;
        private int path;
        private final int base;

        Pool(int base) {
            this.base = base;
            this.length = base;
            this.path = base;
        }

        /** Index of the first allocatable slot (0, or 1 if there is a sentinel). */
        final int base() {
            return base;
        }

        /** Number of slots ever handed out: live items plus those on the dead stack ({@code maxitems} in C). */
        final int maxitems() {
            return length - base;
        }

        /** Whether a freed slot is waiting to be reused. */
        final boolean hasDead() {
            return deadCount > 0;
        }

        /**
         * {@code poolalloc()}: reuse the most recently freed slot, or else take a fresh one. The caller writes the
         * record, and makes room for it in its arrays first.
         */
        final int allocSlot() {
            items++;
            if (deadCount > 0) {
                return dead[--deadCount];
            }
            return length++;
        }

        /** {@code pooldealloc()}: push a slot on the dead stack. The record is left for the caller to mark dead. */
        final void dealloc(int slot) {
            if (deadCount == dead.length) {
                dead = Arrays.copyOf(dead, 2 * dead.length);
            }
            dead[deadCount++] = slot;
            items--;
        }

        /** {@code poolrestart()}: deallocate every item. */
        final void restart() {
            length = base;
            deadCount = 0;
            items = 0;
        }

        /** {@code traversalinit()}. */
        final void traversalinit() {
            path = base;
        }

        /**
         * {@code traverse()}: the next slot, dead or alive, or -1 at the end. Slots allocated since
         * {@link #traversalinit()} are visited too.
         */
        final int traverse() {
            return path >= length ? -1 : path++;
        }
    }

    /** A pool of {@code int} records: the triangles being eaten by the virus. */
    static final class IntPool extends Pool {

        private int[] data = new int[16];

        IntPool() {
            super(0);
        }

        int alloc(int value) {
            int slot = allocSlot();
            if (slot >= data.length) {
                data = grow(data, slot + 1);
            }
            data[slot] = value;
            return slot;
        }

        int get(int slot) {
            return data[slot];
        }
    }

    /** Encroached subsegments waiting to be split. Dead entries have {@code subsegorg == NONE}. */
    static final class BadSubsegPool extends Pool {

        int[] encsubseg = new int[16];
        int[] subsegorg = new int[16];
        int[] subsegdest = new int[16];

        BadSubsegPool() {
            super(0);
        }

        int alloc(int encsubseg, int subsegorg, int subsegdest) {
            int slot = allocSlot();
            if (slot >= this.encsubseg.length) {
                this.encsubseg = grow(this.encsubseg, slot + 1);
                this.subsegorg = grow(this.subsegorg, slot + 1);
                this.subsegdest = grow(this.subsegdest, slot + 1);
            }
            this.encsubseg[slot] = encsubseg;
            this.subsegorg[slot] = subsegorg;
            this.subsegdest[slot] = subsegdest;
            return slot;
        }
    }

    /** Skinny or too-large triangles waiting to be split. */
    static final class BadTriangPool extends Pool {

        int[] poortri = new int[16];
        /** Square of the shortest edge length. */
        double[] key = new double[16];
        int[] triangorg = new int[16];
        int[] triangdest = new int[16];
        int[] triangapex = new int[16];
        /** Slot of the next bad triangle in the same queue, or -1. */
        int[] nexttriang = new int[16];

        BadTriangPool() {
            super(0);
        }

        int alloc(int poortri, double key, int triangorg, int triangdest, int triangapex, int nexttriang) {
            int slot = allocSlot();
            if (slot >= this.poortri.length) {
                reserve(slot + 1);
            }
            this.poortri[slot] = poortri;
            this.key[slot] = key;
            this.triangorg[slot] = triangorg;
            this.triangdest[slot] = triangdest;
            this.triangapex[slot] = triangapex;
            this.nexttriang[slot] = nexttriang;
            return slot;
        }

        /** Make room for this many slots. Nothing depends on the room being there. */
        void reserve(int slots) {
            if (slots > poortri.length) {
                poortri = grow(poortri, slots);
                key = grow(key, slots);
                triangorg = grow(triangorg, slots);
                triangdest = grow(triangdest, slots);
                triangapex = grow(triangapex, slots);
                nexttriang = grow(nexttriang, slots);
            }
        }
    }

    static int[] grow(int[] a, int needed) {
        return needed <= a.length ? a : Arrays.copyOf(a, Math.max(needed, a.length + (a.length >> 1) + 16));
    }

    static double[] grow(double[] a, int needed) {
        return needed <= a.length ? a : Arrays.copyOf(a, Math.max(needed, a.length + (a.length >> 1) + 16));
    }

    static byte[] grow(byte[] a, int needed) {
        return needed <= a.length ? a : Arrays.copyOf(a, Math.max(needed, a.length + (a.length >> 1) + 16));
    }

    static boolean[] grow(boolean[] a, int needed) {
        return needed <= a.length ? a : Arrays.copyOf(a, Math.max(needed, a.length + (a.length >> 1) + 16));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // State
    // ---------------------------------------------------------------------------------------------------------------

    /** Slot 0 is {@code dummytri}. */
    Pool triangles = new Pool(0);

    /** For each triangle slot: the encoded otri adjoining each edge, then the three corners. */
    int[] tri = new int[0];

    /** For each triangle slot, the encoded osub on each edge. As in C, bit 1 of the first is the infection flag. */
    private int[] trisubsegs = new int[0];

    /** The area bound of each triangle slot. Kept only with {@code a} without a number ({@code vararea}), as in C. */
    private double[] triareas = new double[0];

    private boolean vararea;

    /** Triangle attributes, {@code attribstride} per triangle slot. */
    private double[] triattribs = new double[0];

    private int attribstride;

    /** Number of triangle slots in the C pool's first block. */
    int trianglesfirstblock = TRIPERBLOCK;

    /** Slot 0 is {@code dummysub}. */
    Pool subsegs = new Pool(0);

    /** For each subsegment slot: two neighbor links, its endpoints, its segment's endpoints, two triangle links. */
    private int[] sub = new int[0];

    private int[] smark = new int[0];

    private boolean[] sdead = new boolean[0];

    Pool vertices = new Pool(0);

    /** The coordinates of each vertex slot: x at {@code 2 * v}, y at {@code 2 * v + 1}. */
    double[] coords = new double[0];

    /** Vertex attributes, {@code nextras} per vertex slot. */
    private double[] vattribs = new double[0];

    private int[] vmark = new int[0];

    private byte[] vtype = new byte[0];

    private int[] vtri = new int[0];

    /** Slots of triangles being eaten by the virus. */
    IntPool viri = new IntPool();

    BadSubsegPool badsubsegs = new BadSubsegPool();

    BadTriangPool badtriangles = new BadTriangPool();

    /* The transformations of the most recent vertex insertion, oldest first (flipstackers and lastflip in C). */
    int[] flipTri = new int[16];
    byte[] flipKind = new byte[16];
    int flipCount;

    /* The bad triangle queues, from 4095 (highest priority) to 0. A slot of badtriangles, or -1 for none. */
    int[] queuefront = new int[0];
    int[] queuetail = new int[0];
    int[] nextnonemptyq = new int[0];
    int firstnonemptyq = -1;

    double xmin;
    double xmax;
    double ymin;
    double ymax;

    /** Number of input vertices. */
    int invertices;

    /** Number of input segments. */
    int insegments;

    /** Number of input holes. */
    int holes;

    /** Number of input regions. */
    int regions;

    /** Number of input vertices that don't appear in the mesh. */
    int undeads;

    /** Number of output edges. */
    int edges;

    /** Number of attributes per vertex. */
    int nextras;

    /** Number of attributes per triangle. */
    int eextras;

    /** Number of edges in the convex hull. */
    int hullsize;

    /** Number of Steiner points not yet used, or -1 for no limit. */
    int steinerleft = -1;

    /** Are there segments in the triangulation yet? */
    boolean checksegments;

    /** Has quality triangulation begun yet? */
    boolean checkquality;

    /** Number of random samples for point location. */
    long samples = 1;

    /** A recently visited triangle (an encoded otri), to speed up point location, or -1 for none. */
    int recenttri = -1;

    private long randomseed = 1;

    /**
     * Set while {@code randomseed} is not yet known: the vertices were put in order without the original's sort,
     * whose random numbers decide the seed. It is worked out when a random number is first wanted.
     */
    private DivConq.@Nullable PendingSeed seedpending;

    /** An error met where the C original had no way to report one, held until the caller next checks for it. */
    @Nullable TriangleException fault;

    // ---------------------------------------------------------------------------------------------------------------
    // Random numbers
    // ---------------------------------------------------------------------------------------------------------------

    /** The C original's linear congruential generator: the seed after {@code seed}. */
    static long nextseed(long seed) {
        return (seed * 1366 + 150889) % 714025;
    }

    /** The random number between 0 and {@code choices - 1} that the seed {@code seed}, just advanced, gives. */
    static int choice(long seed, int choices) {
        return (int) (seed / (714025 / (choices & 0xFFFFFFFFL) + 1));
    }

    /**
     * {@code randomnation()}: a random number between 0 and {@code choices - 1}. Point location consumes it, so the
     * sequence is part of the output.
     */
    int randomnation(int choices) {
        if (seedpending != null) {
            resolveseed();
        }
        randomseed = nextseed(randomseed);
        return choice(randomseed, choices);
    }

    private void resolveseed() {
        DivConq.PendingSeed pending = seedpending;
        if (pending != null) {
            seedpending = null;
            randomseed = pending.resolve(this);
        }
    }

    /** The state of the random number generator. Not meaningful while the seed is deferred. */
    long seed() {
        return randomseed;
    }

    void setseed(long seed) {
        seedpending = null;
        randomseed = seed;
    }

    /** Leave the seed to be worked out when it is first wanted. */
    void deferseed(DivConq.PendingSeed pending) {
        seedpending = pending;
    }

    /**
     * No more random numbers will be drawn: stop working out the seed, if that is still going on, and wait for the
     * work to stop. The seed is not meaningful afterwards.
     */
    void discardseed() {
        DivConq.PendingSeed pending = seedpending;
        if (pending != null) {
            seedpending = null;
            pending.discard();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Setup
    // ---------------------------------------------------------------------------------------------------------------

    /** {@code initializetrisubpools()}: set up the triangle and subsegment pools with their sentinel records. */
    void initializetrisubpools(Behavior b) {
        /* Room for the regional attribute is reserved from the start; it becomes a counted attribute only after the
        holes are carved. */
        attribstride = eextras + (b.regionattrib() ? 1 : 0);
        trianglesfirstblock = Math.max(Math.max(2 * invertices - 2, 0), TRIPERBLOCK);
        vararea = b.vararea();
        triangles = new Pool(1);
        tri = new int[TRI_STRIDE * 64];
        /* dummytri: bonded to itself on every side (link 0), with no vertices. */
        tri[CORNERS] = NONE;
        tri[CORNERS + 1] = NONE;
        tri[CORNERS + 2] = NONE;
        trisubsegs = new int[3 * 64];
        triareas = vararea ? new double[64] : new double[0];
        if (vararea) {
            triareas[0] = -1.0;
        }
        triattribs = new double[attribstride * 64];
        subsegs = new Pool(1);
        sub = new int[SUB_STRIDE * 64];
        sub[2] = NONE;
        sub[3] = NONE;
        sub[4] = NONE;
        sub[5] = NONE;
        smark = new int[64];
        sdead = new boolean[64];
    }

    /**
     * Make room for the mesh to grow to this many triangles and vertices without its arrays being copied. Nothing
     * depends on the room being there.
     */
    void reserve(long triangleCount, long vertexCount) {
        /* Java fills what it allocates, so the room is real memory, unlike the Rust port's reservation; a guess too
        large to have is skipped, and the arrays grow as they are used. */
        long slots = Math.min(triangleCount + triangles.base(), 1L << 29);
        long vertexSlots = Math.min(vertexCount, 1L << 26);
        try {
            ensureTriangleSlots((int) slots);
            ensureVertexSlots((int) vertexSlots);
        } catch (OutOfMemoryError _) {
            /* Each array is checked on its own when it is next needed. */
        }
    }

    /* Each array is checked on its own, so that one left short by an allocation that failed is grown later. */
    private void ensureTriangleSlots(int slots) {
        tri = grow(tri, need(TRI_STRIDE, slots));
        trisubsegs = grow(trisubsegs, need(3, slots));
        if (vararea) {
            triareas = grow(triareas, slots);
        }
        triattribs = grow(triattribs, need(attribstride, slots));
    }

    private void ensureVertexSlots(int slots) {
        coords = grow(coords, need(2, slots));
        vattribs = grow(vattribs, need(nextras, slots));
        vmark = grow(vmark, slots);
        vtype = grow(vtype, slots);
        vtri = grow(vtri, slots);
    }

    /** {@code stride * slots}, which must fit in an array. */
    private static int need(int stride, int slots) {
        long n = (long) stride * slots;
        if (n > Integer.MAX_VALUE - 8) {
            throw new OutOfMemoryError("the mesh is too large for a Java array");
        }
        return (int) n;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Triangle handles
    // ---------------------------------------------------------------------------------------------------------------

    /** The oriented triangle with slot {@code tri} and orientation {@code orient} (0 to 2). */
    static int otri(int tri, int orient) {
        return (tri << 2) | orient;
    }

    /** The slot of an oriented triangle. */
    static int tri(int otri) {
        return otri >>> 2;
    }

    /** The orientation of an oriented triangle, 0 to 2. */
    static int orient(int otri) {
        return otri & 3;
    }

    /** The next edge (counterclockwise) of the triangle. */
    static int lnext(int otri) {
        return (otri & ~3) | plus1mod3(otri & 3);
    }

    /** The previous edge (clockwise) of the triangle. */
    static int lprev(int otri) {
        return (otri & ~3) | minus1mod3(otri & 3);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Triangles
    // ---------------------------------------------------------------------------------------------------------------

    /** {@code maketriangle()}: a new triangle, bonded to {@code dummytri} on every side, with orientation zero. */
    int maketriangle() {
        int t = triangles.allocSlot();
        if (t >= 1 << 29) {
            throw new IllegalStateException("the mesh has too many triangles");
        }
        ensureTriangleSlots(t + 1);
        int at = TRI_STRIDE * t;
        tri[at] = 0;
        tri[at + 1] = 0;
        tri[at + 2] = 0;
        tri[at + CORNERS] = NONE;
        tri[at + CORNERS + 1] = NONE;
        tri[at + CORNERS + 2] = NONE;
        trisubsegs[3 * t] = 0;
        trisubsegs[3 * t + 1] = 0;
        trisubsegs[3 * t + 2] = 0;
        if (vararea) {
            triareas[t] = -1.0;
        }
        if (attribstride > 0) {
            /* Only the counted attributes are cleared, as in C; the reserved regional attribute keeps whatever a
            recycled slot held. */
            for (int i = t * attribstride, end = i + eextras; i < end; i++) {
                triattribs[i] = 0.0;
            }
        }
        return t << 2;
    }

    /**
     * Make {@code count} triangles at once, as that many calls of {@link #maketriangle()} would when no triangle has
     * ever been freed, and return the slot of the first. Their links and corners are left zero for the caller to fill
     * in.
     */
    int maketriangles(int count) {
        if (triangles.hasDead()) {
            throw new IllegalStateException("a freed triangle is waiting to be reused");
        }
        int first = triangles.length;
        long total = (long) first + count;
        if (total > 1 << 29) {
            throw new IllegalStateException("the mesh has too many triangles");
        }
        ensureTriangleSlots((int) total);
        Arrays.fill(tri, TRI_STRIDE * first, TRI_STRIDE * (int) total, 0);
        Arrays.fill(trisubsegs, 3 * first, 3 * (int) total, 0);
        if (vararea) {
            Arrays.fill(triareas, first, (int) total, -1.0);
        }
        Arrays.fill(triattribs, attribstride * first, attribstride * (int) total, 0.0);
        triangles.length = (int) total;
        triangles.items += count;
        return first;
    }

    /** {@code triangledealloc()}: free a triangle, marking it dead. */
    void triangledealloc(int t) {
        /* killtri(). The first corner is cleared in case a bad triangle entry still refers to this triangle. */
        tri[TRI_STRIDE * t + 1] = DEADLINK;
        tri[TRI_STRIDE * t + CORNERS] = NONE;
        triangles.dealloc(t);
    }

    /** {@code triangletraverse()}: the next live triangle slot, or -1. Start with {@code triangles.traversalinit()}. */
    int triangletraverse() {
        while (true) {
            int t = triangles.traverse();
            if (t < 0 || !deadtri(t)) {
                return t;
            }
        }
    }

    boolean deadtri(int t) {
        return tri[TRI_STRIDE * t + 1] == DEADLINK;
    }

    /** {@code m->dummytri[0] = encode(otri)}: point {@code dummytri}'s first link at a triangle. */
    void setdummytri0(int otri) {
        tri[0] = otri;
    }

    /** The abutting triangle on the same edge. The edge direction is necessarily reversed. */
    int sym(int otri) {
        return tri[TRI_STRIDE * (otri >>> 2) + (otri & 3)];
    }

    /** The next edge counterclockwise with the same origin. */
    int onext(int otri) {
        return sym(lprev(otri));
    }

    /** The next edge clockwise with the same origin. */
    int oprev(int otri) {
        return lnext(sym(otri));
    }

    /** The next edge counterclockwise with the same destination. */
    int dnext(int otri) {
        return lprev(sym(otri));
    }

    /** The next edge clockwise with the same destination. */
    int dprev(int otri) {
        return sym(lnext(otri));
    }

    int org(int otri) {
        return tri[TRI_STRIDE * (otri >>> 2) + CORNERS + plus1mod3(otri & 3)];
    }

    int dest(int otri) {
        return tri[TRI_STRIDE * (otri >>> 2) + CORNERS + minus1mod3(otri & 3)];
    }

    int apex(int otri) {
        return tri[TRI_STRIDE * (otri >>> 2) + CORNERS + (otri & 3)];
    }

    void setorg(int otri, int vertex) {
        tri[TRI_STRIDE * (otri >>> 2) + CORNERS + plus1mod3(otri & 3)] = vertex;
    }

    void setdest(int otri, int vertex) {
        tri[TRI_STRIDE * (otri >>> 2) + CORNERS + minus1mod3(otri & 3)] = vertex;
    }

    void setapex(int otri, int vertex) {
        tri[TRI_STRIDE * (otri >>> 2) + CORNERS + (otri & 3)] = vertex;
    }

    /** Bond two triangles together at the given edges. */
    void bond(int otri1, int otri2) {
        tri[TRI_STRIDE * (otri1 >>> 2) + (otri1 & 3)] = otri2;
        tri[TRI_STRIDE * (otri2 >>> 2) + (otri2 & 3)] = otri1;
    }

    /** Dissolve a bond from one side. The other triangle will still think it's connected to this one. */
    void dissolve(int otri) {
        tri[TRI_STRIDE * (otri >>> 2) + (otri & 3)] = 0;
    }

    void infect(int otri) {
        trisubsegs[3 * (otri >>> 2)] |= 2;
    }

    void uninfect(int otri) {
        trisubsegs[3 * (otri >>> 2)] &= ~2;
    }

    boolean infected(int otri) {
        return (trisubsegs[3 * (otri >>> 2)] & 2) != 0;
    }

    double elemattribute(int otri, int attnum) {
        return triattribs[(otri >>> 2) * attribstride + attnum];
    }

    void setelemattribute(int otri, int attnum, double value) {
        triattribs[(otri >>> 2) * attribstride + attnum] = value;
    }

    double areabound(int otri) {
        return triareas[otri >>> 2];
    }

    void setareabound(int otri, double value) {
        triareas[otri >>> 2] = value;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Subsegment handles
    // ---------------------------------------------------------------------------------------------------------------

    /** The oriented subsegment with slot {@code ss} and orientation {@code ssorient} (0 or 1). */
    static int osub(int ss, int ssorient) {
        return (ss << 2) | ssorient;
    }

    /** The slot of an oriented subsegment. */
    static int ss(int osub) {
        return osub >>> 2;
    }

    /** The orientation of an oriented subsegment, 0 or 1. */
    static int ssorient(int osub) {
        return osub & 1;
    }

    /** The same subsegment seen from the other side. */
    static int ssym(int osub) {
        return osub ^ 1;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Subsegments
    // ---------------------------------------------------------------------------------------------------------------

    /** {@code makesubseg()}: a new subsegment with orientation zero. */
    int makesubseg() {
        int s = subsegs.allocSlot();
        if (s >= 1 << 29) {
            throw new IllegalStateException("the mesh has too many subsegments");
        }
        sub = grow(sub, need(SUB_STRIDE, s + 1));
        smark = grow(smark, s + 1);
        sdead = grow(sdead, s + 1);
        int at = SUB_STRIDE * s;
        sub[at] = 0;
        sub[at + 1] = 0;
        sub[at + 2] = NONE;
        sub[at + 3] = NONE;
        sub[at + 4] = NONE;
        sub[at + 5] = NONE;
        sub[at + 6] = 0;
        sub[at + 7] = 0;
        smark[s] = 0;
        sdead[s] = false;
        return s << 2;
    }

    /** {@code subsegdealloc()}: free a subsegment, marking it dead. */
    void subsegdealloc(int s) {
        /* killsubseg(). The first vertex is cleared in case a bad subsegment entry still refers to it. */
        sdead[s] = true;
        sub[SUB_STRIDE * s + 2] = NONE;
        subsegs.dealloc(s);
    }

    /** {@code subsegtraverse()}: the next live subsegment slot, or -1. Start with {@code subsegs.traversalinit()}. */
    int subsegtraverse() {
        while (true) {
            int s = subsegs.traverse();
            if (s < 0 || !deadsubseg(s)) {
                return s;
            }
        }
    }

    boolean deadsubseg(int s) {
        return sdead[s];
    }

    /** The other subsegment (from the same segment) that shares the same origin. */
    int spivot(int osub) {
        return sub[SUB_STRIDE * (osub >>> 2) + (osub & 1)] & ~2;
    }

    /** The next subsegment (from the same segment) in sequence; one whose origin is this one's destination. */
    int snext(int osub) {
        return sub[SUB_STRIDE * (osub >>> 2) + 1 - (osub & 1)] & ~2;
    }

    int sorg(int osub) {
        return sub[SUB_STRIDE * (osub >>> 2) + 2 + (osub & 1)];
    }

    int sdest(int osub) {
        return sub[SUB_STRIDE * (osub >>> 2) + 3 - (osub & 1)];
    }

    void setsorg(int osub, int vertex) {
        sub[SUB_STRIDE * (osub >>> 2) + 2 + (osub & 1)] = vertex;
    }

    void setsdest(int osub, int vertex) {
        sub[SUB_STRIDE * (osub >>> 2) + 3 - (osub & 1)] = vertex;
    }

    int segorg(int osub) {
        return sub[SUB_STRIDE * (osub >>> 2) + 4 + (osub & 1)];
    }

    int segdest(int osub) {
        return sub[SUB_STRIDE * (osub >>> 2) + 5 - (osub & 1)];
    }

    void setsegorg(int osub, int vertex) {
        sub[SUB_STRIDE * (osub >>> 2) + 4 + (osub & 1)] = vertex;
    }

    void setsegdest(int osub, int vertex) {
        sub[SUB_STRIDE * (osub >>> 2) + 5 - (osub & 1)] = vertex;
    }

    /** The subsegment's boundary marker. */
    int mark(int osub) {
        return smark[osub >>> 2];
    }

    void setmark(int osub, int value) {
        smark[osub >>> 2] = value;
    }

    /** Bond two subsegments together at their origins. */
    void sbond(int osub1, int osub2) {
        sub[SUB_STRIDE * (osub1 >>> 2) + (osub1 & 1)] = osub2;
        sub[SUB_STRIDE * (osub2 >>> 2) + (osub2 & 1)] = osub1;
    }

    /** Dissolve a subsegment bond from one side. */
    void sdissolve(int osub) {
        sub[SUB_STRIDE * (osub >>> 2) + (osub & 1)] = 0;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Triangles and subsegments
    // ---------------------------------------------------------------------------------------------------------------

    /** The subsegment abutting a triangle edge. */
    int tspivot(int otri) {
        return trisubsegs[3 * (otri >>> 2) + (otri & 3)] & ~2;
    }

    /** The triangle abutting a subsegment side. */
    int stpivot(int osub) {
        return sub[SUB_STRIDE * (osub >>> 2) + 6 + (osub & 1)];
    }

    /** Bond a triangle to a subsegment. As in C, bonding at orientation 0 overwrites the infection flag. */
    void tsbond(int otri, int osub) {
        trisubsegs[3 * (otri >>> 2) + (otri & 3)] = osub;
        sub[SUB_STRIDE * (osub >>> 2) + 6 + (osub & 1)] = otri;
    }

    /** Dissolve a bond from the triangle side. As in C, dissolving at orientation 0 clears the infection flag. */
    void tsdissolve(int otri) {
        trisubsegs[3 * (otri >>> 2) + (otri & 3)] = 0;
    }

    /** Dissolve a bond from the subsegment side. */
    void stdissolve(int osub) {
        sub[SUB_STRIDE * (osub >>> 2) + 6 + (osub & 1)] = 0;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Vertices
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Allocate a vertex ({@code poolalloc(&m->vertices)} in C). Its coordinates and attributes are unspecified until
     * set; its marker is 0 and its type is {@link #INPUTVERTEX}.
     */
    int vertexalloc() {
        int v = vertices.allocSlot();
        ensureVertexSlots(v + 1);
        vmark[v] = 0;
        vtype[v] = INPUTVERTEX;
        vtri[v] = 0;
        return v;
    }

    /**
     * Allocate the input vertices and set their coordinates, attributes, and boundary markers, which is what
     * {@code transfernodes()} does one vertex at a time. The mesh must have no vertices yet.
     */
    void inputvertices(double[] points, int count, double @Nullable [] attributes, int @Nullable [] markers) {
        if (vertices.length != 0) {
            throw new IllegalStateException("the mesh already has vertices");
        }
        ensureVertexSlots(count);
        System.arraycopy(points, 0, coords, 0, 2 * count);
        if (attributes != null && nextras > 0) {
            System.arraycopy(attributes, 0, vattribs, 0, nextras * count);
        }
        if (markers != null) {
            System.arraycopy(markers, 0, vmark, 0, count);
        } else {
            Arrays.fill(vmark, 0, count, 0);
        }
        Arrays.fill(vtype, 0, count, INPUTVERTEX);
        Arrays.fill(vtri, 0, count, 0);
        vertices.length = count;
        vertices.items = count;
    }

    /** {@code vertexdealloc()}: free a vertex, marking it dead. */
    void vertexdealloc(int vertex) {
        vtype[vertex] = DEADVERTEX;
        vertices.dealloc(vertex);
    }

    /** {@code getvertex()}: the vertex with the given number, where the first is {@code b.firstnumber()}. */
    static int getvertex(Behavior b, int number) {
        return number - b.firstnumber();
    }

    /** Element {@code i} of the vertex's reals: 0 is x, 1 is y, and 2 onward are the attributes. */
    double vreal(int vertex, int i) {
        return i < 2 ? coords[2 * vertex + i] : vattribs[vertex * nextras + i - 2];
    }

    void setvreal(int vertex, int i, double value) {
        if (i < 2) {
            coords[2 * vertex + i] = value;
        } else {
            vattribs[vertex * nextras + i - 2] = value;
        }
    }

    double x(int vertex) {
        return coords[2 * vertex];
    }

    double y(int vertex) {
        return coords[2 * vertex + 1];
    }

    int vertexmark(int vertex) {
        return vmark[vertex];
    }

    void setvertexmark(int vertex, int value) {
        vmark[vertex] = value;
    }

    byte vertextype(int vertex) {
        return vtype[vertex];
    }

    void setvertextype(int vertex, byte value) {
        vtype[vertex] = value;
    }

    /** An encoded otri that may have this vertex as its origin. */
    int vertex2tri(int vertex) {
        return vtri[vertex];
    }

    void setvertex2tri(int vertex, int otri) {
        vtri[vertex] = otri;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Bad subsegments and the flip stack
    // ---------------------------------------------------------------------------------------------------------------

    /** {@code badsubsegdealloc()}: free a bad subsegment, marking it dead. */
    void badsubsegdealloc(int slot) {
        badsubsegs.subsegorg[slot] = NONE;
        badsubsegs.dealloc(slot);
    }

    /** {@code badsubsegtraverse()}: the next live bad subsegment, or -1. Start with {@code traversalinit()}. */
    int badsubsegtraverse() {
        while (true) {
            int slot = badsubsegs.traverse();
            if (slot < 0 || badsubsegs.subsegorg[slot] != NONE) {
                return slot;
            }
        }
    }

    /** Push a transformation on the flip stack. */
    void flipstackPush(int flippedtri, byte kind) {
        if (flipCount == flipTri.length) {
            flipTri = grow(flipTri, flipCount + 1);
            flipKind = grow(flipKind, flipCount + 1);
        }
        flipTri[flipCount] = flippedtri;
        flipKind[flipCount] = kind;
        flipCount++;
    }
}
