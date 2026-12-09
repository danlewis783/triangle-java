package com.example.placeholder.triangle.impl.java;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

/**
 * Divide-and-conquer Delaunay triangulation (divconq.rs of the Rust port).
 * <p>
 * The divide-and-conquer bounding box
 * <p>
 * I originally implemented the divide-and-conquer and incremental Delaunay triangulations using the edge-based data
 * structure presented by Guibas and Stolfi. Switching to a triangle-based data structure doubled the speed. However, I
 * had to think of a few extra tricks to maintain the elegance of the original algorithms.
 * <p>
 * The "bounding box" used by my variant of the divide-and-conquer algorithm uses one triangle for each edge of the
 * convex hull of the triangulation. These bounding triangles all share a common apical vertex, which is represented by
 * NULL and which represents nothing. The bounding triangles are linked in a circular fan about this NULL vertex, and
 * the edges on the convex hull of the triangulation appear opposite the NULL vertex. You might find it easiest to
 * imagine that the NULL vertex is a point in 3D space behind the center of the triangulation, and that the bounding
 * triangles form a sort of cone.
 * <p>
 * This bounding box makes it easy to represent degenerate cases. For instance, the triangulation of two vertices is a
 * single edge. This edge is represented by two bounding box triangles, one on each "side" of the edge. These triangles
 * are also linked together in a fan about the NULL vertex.
 * <p>
 * The bounding box also makes it easy to traverse the convex hull, as the divide-and-conquer algorithm needs to do.
 * <p>
 * <b>How this differs from the original, and why the result does not</b>
 * <p>
 * The original sorts an array of pointers to the vertices by x-coordinate, discards duplicates, shuffles each half
 * with alternating cuts, and then triangulates recursively, all on one thread. Three things are done differently here.
 * None of them changes the mesh that comes out.
 * <p>
 * <b>The vertices are sorted as records.</b> {@link Sites} holds the vertices' coordinates beside their indices, so a
 * comparison reads memory in sequence instead of following a pointer to wherever the vertex happens to be.
 * <p>
 * <b>The sort is usually skipped.</b> When no two vertices are at the same place, the order the original arrives at
 * is fully determined by the coordinates: each cut puts the lexicographically smallest half first, and subsets of two
 * or three vertices end up sorted by x. {@link #arrangeFast} produces that order with one selection per cut and no
 * initial sort, and finds out on the way whether two vertices coincide. If two do, which of them survives depends on
 * the order the original's quicksort leaves them in, so {@link #arrangeExact}, the original's procedure, is run
 * instead.
 * <p>
 * The original's sort also draws random numbers, and the state it leaves the generator in decides the random samples
 * that point location takes later. That state can only be had by running the original's sort, so when it may be
 * wanted (see {@link PendingSeed}) the sort is run on another thread while this one gets on with the triangulation.
 * <p>
 * <b>The recursion runs in parallel.</b> A subproblem of {@code k} vertices makes exactly {@code 2k - 2} triangles:
 * two or four at the bottom of the recursion, and two more at every merge. None is freed until the bounding box is
 * removed, so the original hands out consecutive triangles: first the left half's, then the right half's, then the
 * merge's two. Here each call is given that range of the arena as a range of its own, so two halves can be
 * triangulated at the same time and every triangle still gets the index it has in the original.
 * <p>
 * While the triangles are being made, their vertices are named by place in the sorted order rather than by index in
 * the mesh, so that the coordinates a subproblem reads are next to one another.
 */
final class DivConq {

    private DivConq() {}

    /** The fewest vertices worth a thread of their own. Tests may lower it. */
    static final AtomicInteger GRAIN = new AtomicInteger(8192);

    /** The number of threads to use: what the {@code T} switch says, or else as many as the machine has processors. */
    static int threads(Behavior b) {
        return b.threads > 0 ? b.threads : Math.max(Runtime.getRuntime().availableProcessors(), 1);
    }

    /**
     * How many more threads may be put to work.
     * <p>
     * A recursion that divides its work asks for a thread wherever the work is large enough, and gets one when one is
     * free. That keeps every thread busy however unevenly the work turns out to be divided, which giving each half of
     * the work half of the threads does not.
     */
    static final class Budget {

        final AtomicInteger free;

        /** A budget for {@code threads} threads, the calling one included. */
        Budget(int threads) {
            free = new AtomicInteger(threads - 1);
        }

        boolean take() {
            int now = free.get();
            while (now > 0) {
                if (free.compareAndSet(now, now - 1)) {
                    return true;
                }
                now = free.get();
            }
            return false;
        }

        void give() {
            free.incrementAndGet();
        }

        /**
         * Take a thread back that was given up for a while. There may be one thread too many until another finishes.
         */
        void retake() {
            free.decrementAndGet();
        }
    }

    /**
     * Run {@code left} and {@code right}. If {@code fork} is set and the budget has a thread to spare, {@code left}
     * runs on a thread of its own, provided that one can be started.
     * <p>
     * The recursions call {@link #forked} themselves after taking a thread, so that no task objects are made where
     * none is forked.
     */
    static void join(Budget budget, boolean fork, Runnable left, Runnable right) {
        if (!(fork && budget.take())) {
            left.run();
            right.run();
            return;
        }
        forked(budget, left, right);
    }

    /**
     * The rest of {@link #join} once a thread has been taken from the budget: {@code left} on a new thread if one can
     * be started, {@code right} on this one. Returns only when both are done, and rethrows what either threw.
     */
    static void forked(Budget budget, Runnable left, Runnable right) {
        // The new thread takes `left` out of this slot, so that it is still here to be run if the thread cannot be
        // started.
        AtomicReference<@Nullable Runnable> slot = new AtomicReference<>(left);
        Throwable[] thrown = new Throwable[1];
        Thread helper = new Thread(() -> {
            try {
                Runnable task = slot.getAndSet(null);
                if (task != null) {
                    task.run();
                }
            } catch (Throwable t) {
                thrown[0] = t;
            } finally {
                budget.give();
            }
        }, "triangle-divconq");
        helper.setDaemon(true);
        boolean started = start(helper);
        Throwable failure = null;
        try {
            right.run();
        } catch (Throwable t) {
            failure = t;
        }
        if (started) {
            // While this thread waits, another may work in its place.
            budget.give();
            joinUninterruptibly(helper);
            budget.retake();
            if (failure == null) {
                failure = thrown[0];
            }
        } else {
            budget.give();
        }
        if (failure != null) {
            throw rethrow(failure);
        }
        Runnable task = slot.getAndSet(null);
        if (task != null) {
            task.run();
        }
    }

    /** Start a thread; false if the system has none to give. */
    private static boolean start(Thread thread) {
        try {
            thread.start();
            return true;
        } catch (OutOfMemoryError e) {
            // "unable to create native thread": the work is done on the calling thread instead.
            return false;
        }
    }

    /** Wait for a thread to end, however often this thread is interrupted, and keep the interrupt for later. */
    private static void joinUninterruptibly(Thread thread) {
        boolean interrupted = false;
        while (true) {
            try {
                thread.join();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Throw again what another thread threw. */
    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException) {
            throw (RuntimeException) t;
        }
        if (t instanceof Error) {
            throw (Error) t;
        }
        throw new IllegalStateException(t);
    }

    /** Work on a range of items, {@code from} inclusive to {@code to} exclusive. */
    interface Piece {

        void run(int from, int to);
    }

    /**
     * Run {@code work} on all of the items {@code from} to {@code to}, split into as many pieces as there are threads.
     */
    static void inPieces(int from, int to, int threads, Piece work) {
        int length = to - from;
        if (threads <= 1 || length < 2) {
            work.run(from, to);
        } else {
            int leftthreads = threads / 2;
            int middle = from + length / threads * leftthreads;
            // Each piece gets a thread whatever else is running.
            Budget unlimited = new Budget(2);
            join(
                    unlimited,
                    true,
                    () -> inPieces(from, middle, leftthreads, work),
                    () -> inPieces(middle, to, threads - leftthreads, work));
        }
    }

    /** Run {@code work} on every item, in no particular order, on up to {@code threads} threads. */
    static <T> void each(T[] items, int threads, Consumer<? super T> work) {
        int workers = Math.min(threads, items.length);
        if (workers <= 1) {
            for (T item : items) {
                work.accept(item);
            }
            return;
        }
        // Every thread takes the next item for as long as there is one.
        AtomicInteger queue = new AtomicInteger();
        AtomicReference<@Nullable Throwable> failure = new AtomicReference<>();
        Runnable run = () -> {
            try {
                while (true) {
                    int i = queue.getAndIncrement();
                    if (i >= items.length) {
                        break;
                    }
                    work.accept(items[i]);
                }
            } catch (Throwable t) {
                failure.compareAndSet(null, t);
            }
        };
        Thread[] helpers = new Thread[workers - 1];
        int started = 0;
        for (int i = 1; i < workers; i++) {
            Thread helper = new Thread(run, "triangle-each");
            helper.setDaemon(true);
            // A thread that cannot be started leaves more for the others.
            if (start(helper)) {
                helpers[started++] = helper;
            }
        }
        run.run();
        for (int i = 0; i < started; i++) {
            joinUninterruptibly(helpers[i]);
        }
        Throwable t = failure.get();
        if (t != null) {
            throw rethrow(t);
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Putting the vertices in order
    // ---------------------------------------------------------------------------------------------------------------

    /** How many vertices {@link Keys#partition} looks at together. */
    static final int BLOCK = 64;

    /**
     * Items being put in order as the original's sort does: what it asks of a vertex is where it stands relative to a
     * pivot, in the order of the coordinate on {@code axis} with the other coordinate to break ties.
     * <p>
     * The pivot and the scratch space belong to the object, so one thread at a time may partition it.
     */
    abstract static class Keys {

        private final byte[] leftstops = new byte[BLOCK];
        private final byte[] rightstops = new byte[BLOCK];

        /** Make a copy of item {@code i} the pivot. */
        abstract void pivot(int i);

        /** Is item {@code i} before the pivot? */
        abstract boolean before(int axis, int i);

        /** Is item {@code i} after the pivot? */
        abstract boolean after(int axis, int i);

        /** Is item {@code i} after item {@code j}? */
        abstract boolean after(int axis, int i, int j);

        abstract void swap(int i, int j);

        /**
         * The partitioning loop that {@code vertexsort()} and {@code vertexmedian()} share, on the {@code n} items from
         * {@code lo} on, around the pivot: the same swaps and the same result as the original's loop, by a route that
         * is easier on the processor.
         * <p>
         * The original looks from the left for a vertex that is not before the pivot, then from the right for one
         * that is not after it, and swaps the two; and so on until the two searches meet. Each search ends on a
         * comparison whose outcome cannot be predicted.
         * <p>
         * Call a vertex the left search would stop at a left stop, and likewise a right stop. The original swaps the
         * first left stop with the first right stop, the second with the second, and so on, for as long as the left
         * one is the farther left. Whether a vertex is a stop depends only on the vertex, as long as no swap has
         * reached it. So here the stops of a block of vertices at each end are found first, with no branching, and
         * then swapped in pairs in the same order. While the two blocks do not overlap, every left stop is to the left
         * of every right stop, so these are swaps the original makes. Once the unexamined middle is too short for two
         * blocks, {@link #partitionEnd} takes over from the last swap.
         *
         * @return the final {@code left} and {@code right}, relative to {@code lo}, packed by {@link #pack}
         */
        final long partition(int axis, int lo, int n) {
            // Everything before `low` and everything from `high` on has been examined, and has no stops left in it.
            // The next blocks are the `BLOCK` vertices from `low` on and the `BLOCK` vertices before `high`.
            int low = 0;
            int high = n;
            // The stops of each block that have not been swapped yet: `leftstops[i]` is at `low + leftstops[i]` and
            // `rightstops[i]` at `high - 1 - rightstops[i]`, for `i` in `leftnext..leftcount` and likewise.
            byte[] leftstops = this.leftstops;
            byte[] rightstops = this.rightstops;
            int leftnext = 0;
            int leftcount = 0;
            int rightnext = 0;
            int rightcount = 0;
            // Where the original's `left` and `right` are: at the last swap.
            int left = -1;
            int right = n;
            while (high - low > 2 * BLOCK) {
                if (leftnext == leftcount) {
                    leftnext = 0;
                    leftcount = 0;
                    for (int offset = 0; offset < BLOCK; offset++) {
                        leftstops[leftcount] = (byte) offset;
                        leftcount += before(axis, lo + low + offset) ? 0 : 1;
                    }
                }
                if (rightnext == rightcount) {
                    rightnext = 0;
                    rightcount = 0;
                    for (int offset = 0; offset < BLOCK; offset++) {
                        rightstops[rightcount] = (byte) offset;
                        rightcount += after(axis, lo + high - 1 - offset) ? 0 : 1;
                    }
                }
                int pairs = Math.min(leftcount - leftnext, rightcount - rightnext);
                for (int pair = 0; pair < pairs; pair++) {
                    int leftstop = low + leftstops[leftnext + pair];
                    int rightstop = high - 1 - rightstops[rightnext + pair];
                    swap(lo + leftstop, lo + rightstop);
                    left = leftstop;
                    right = rightstop;
                }
                leftnext += pairs;
                rightnext += pairs;
                if (leftnext == leftcount) {
                    low += BLOCK;
                }
                if (rightnext == rightcount) {
                    high -= BLOCK;
                }
            }
            // Nothing before `low` would stop the left search, so it may as well start there; unless the last swap
            // was farther on, in a block that still has stops, in which case what was swapped into the block must not
            // be looked at again. Likewise on the right. Everything from `high` on would stop the left search, so
            // bounding it by `high` instead of by the last swap, as the original does, changes nothing.
            left = Math.max(left, low - 1);
            right = Math.min(right, high);
            return partitionEnd(axis, lo, left, right);
        }

        /**
         * Finish a partition as the original's loop would, given that at most 128 vertices lie between {@code left}
         * and {@code right} (relative to {@code lo}).
         * <p>
         * The stops among those vertices are found first, without branching, as one bit each, in a 128-bit set held
         * as two longs. The original's searches then become searches for a bit.
         *
         * @return the final {@code left} and {@code right}, relative to {@code lo}, packed by {@link #pack}
         */
        final long partitionEnd(int axis, int lo, int left, int right) {
            int first = left + 1;
            assert right - first <= 128;
            // Bit `i` is for the vertex at `first + i`; `0` holds bits 0 to 63 and `1` bits 64 to 127.
            long leftstops0 = 0;
            long leftstops1 = 0;
            long rightstops0 = 0;
            long rightstops1 = 0;
            int between = right - first;
            for (int bit = 0; bit < between; bit++) {
                int at = lo + first + bit;
                long notbefore = before(axis, at) ? 0 : 1;
                long notafter = after(axis, at) ? 0 : 1;
                if (bit < 64) {
                    leftstops0 |= notbefore << bit;
                    rightstops0 |= notafter << bit;
                } else {
                    leftstops1 |= notbefore << (bit - 64);
                    rightstops1 |= notafter << (bit - 64);
                }
            }
            while (true) {
                // Search for a vertex that is too large for the left. The search goes no farther than `right`, where
                // it would stop anyway: what is there was swapped there from the left.
                int newleft;
                if ((leftstops0 | leftstops1) == 0) {
                    newleft = right;
                } else {
                    newleft = first + (leftstops0 != 0
                            ? Long.numberOfTrailingZeros(leftstops0)
                            : 64 + Long.numberOfTrailingZeros(leftstops1));
                }
                // Search for a vertex that is too small for the right, going no farther than one place beyond
                // `newleft`.
                long reachable0;
                long reachable1;
                if (newleft == right) {
                    reachable0 = 0;
                    reachable1 = 0;
                } else {
                    int shift = newleft - first;
                    if (shift == 0) {
                        reachable0 = rightstops0;
                        reachable1 = rightstops1;
                    } else if (shift < 64) {
                        reachable0 = (rightstops0 >>> shift) | (rightstops1 << (64 - shift));
                        reachable1 = rightstops1 >>> shift;
                    } else {
                        reachable0 = rightstops1 >>> (shift - 64);
                        reachable1 = 0;
                    }
                }
                int newright;
                if ((reachable0 | reachable1) == 0) {
                    newright = newleft - 1;
                } else {
                    int leadingzeros = reachable1 != 0
                            ? Long.numberOfLeadingZeros(reachable1)
                            : 64 + Long.numberOfLeadingZeros(reachable0);
                    newright = newleft + 127 - leadingzeros;
                }
                if (newleft >= newright) {
                    return pack(newleft, newright);
                }
                // Swap the left and right vertices.
                swap(lo + newleft, lo + newright);
                left = newleft;
                right = newright;
                // Only what lies strictly between the two is still to be searched: the bits from `left - first + 1`
                // up to but not including `right - first`.
                int from = left - first + 1;
                int to = right - first;
                long unsearched0 = (from < 64 ? -1L << from : 0) & (to < 64 ? (1L << to) - 1 : -1L);
                long unsearched1 = (from < 64 ? -1L : -1L << (from - 64)) & (to < 64 ? 0 : (1L << (to - 64)) - 1);
                leftstops0 &= unsearched0;
                leftstops1 &= unsearched1;
                rightstops0 &= unsearched0;
                rightstops1 &= unsearched1;
            }
        }
    }

    /** Two ints in a long: {@code high} in the upper half. */
    static long pack(int high, int low) {
        return ((long) high << 32) | (low & 0xFFFFFFFFL);
    }

    /** The upper int of {@link #pack}. */
    static int high(long packed) {
        return (int) (packed >> 32);
    }

    /** The lower int of {@link #pack}. */
    static int low(long packed) {
        return (int) packed;
    }

    /**
     * Vertices being put in order: their coordinates ({@code p[2i]} and {@code p[2i + 1]}) and their indices in the
     * mesh ({@code id[i]}), for {@code i} below {@code count}. A vertex is a {@code Site} of the Rust port.
     * <p>
     * The same layout serves for the vertices known by rank and y-coordinate that the shuffle for alternating cuts is
     * replayed on (the Rust port's {@code RankAndY}): there {@code p[2i]} is the rank, as a double, and {@code id[i]}
     * the rank too. Ranks are distinct, so where the Rust port compares ranks alone, the comparison of the pair (rank,
     * y) here has the same outcome; and on y with the rank to break ties, it is the same comparison.
     */
    static final class Sites extends Keys {

        /** Ranges no longer than this are sorted by insertion. */
        private static final int INSERTION = 16;

        double[] p;
        int[] id;
        int count;
        private final double[] pivot = new double[2];

        Sites(int capacity) {
            p = new double[2 * capacity];
            id = new int[capacity];
        }

        /** Append a vertex, making room if need be. */
        void add(double x, double y, int index) {
            if (count == id.length) {
                int capacity = Math.max(16, 2 * count);
                p = Arrays.copyOf(p, 2 * capacity);
                id = Arrays.copyOf(id, capacity);
            }
            p[2 * count] = x;
            p[2 * count + 1] = y;
            id[count] = index;
            count++;
        }

        /** Are the vertices at {@code i} and {@code j} at the same place? */
        boolean same(int i, int j) {
            return p[2 * i] == p[2 * j] && p[2 * i + 1] == p[2 * j + 1];
        }

        @Override
        void pivot(int i) {
            pivot[0] = p[2 * i];
            pivot[1] = p[2 * i + 1];
        }

        @Override
        boolean before(int axis, int i) {
            double a = p[2 * i + axis];
            double pa = pivot[axis];
            return a < pa || (a == pa && p[2 * i + 1 - axis] < pivot[1 - axis]);
        }

        @Override
        boolean after(int axis, int i) {
            double a = p[2 * i + axis];
            double pa = pivot[axis];
            return a > pa || (a == pa && p[2 * i + 1 - axis] > pivot[1 - axis]);
        }

        @Override
        boolean after(int axis, int i, int j) {
            return less(axis, j, i);
        }

        @Override
        void swap(int i, int j) {
            double x = p[2 * i];
            double y = p[2 * i + 1];
            p[2 * i] = p[2 * j];
            p[2 * i + 1] = p[2 * j + 1];
            p[2 * j] = x;
            p[2 * j + 1] = y;
            int t = id[i];
            id[i] = id[j];
            id[j] = t;
        }

        /**
         * Is the vertex at {@code i} before the one at {@code j}, by the coordinate on {@code axis} and then the
         * other? This is the Rust port's {@code compare::<AXIS>(a, b) == Less}.
         */
        boolean less(int axis, int i, int j) {
            double a = p[2 * i + axis];
            double c = p[2 * j + axis];
            return a < c || (a == c && p[2 * i + 1 - axis] < p[2 * j + 1 - axis]);
        }

        /*
         * The sorting and selection that the Rust port leaves to the standard library (sort_unstable_by and
         * select_nth_unstable_by). Their results are used only when no two vertices are at the same place, and then
         * the order is a total one and any correct algorithm gives the same result. They keep the pivot in locals, so
         * that threads may work on different ranges of one array at once.
         */

        /** Sort the vertices {@code lo} to {@code hi} (exclusive) by the coordinate on {@code axis}, then the other. */
        void sort(int axis, int lo, int hi) {
            introsort(axis, lo, hi, 2 * (32 - Integer.numberOfLeadingZeros(Math.max(hi - lo, 1))));
        }

        /**
         * Put the vertex that belongs at {@code nth} there, with everything before it at or before it and everything
         * after it at or after it.
         */
        void select(int axis, int lo, int hi, int nth) {
            int depth = 2 * (32 - Integer.numberOfLeadingZeros(Math.max(hi - lo, 1)));
            while (hi - lo > INSERTION) {
                if (depth-- == 0) {
                    sort(axis, lo, hi);
                    return;
                }
                int j = split(axis, lo, hi);
                if (nth <= j) {
                    hi = j + 1;
                } else {
                    lo = j + 1;
                }
            }
            insertion(axis, lo, hi);
        }

        private void introsort(int axis, int lo, int hi, int depth) {
            while (hi - lo > INSERTION) {
                if (depth == 0) {
                    heapsort(axis, lo, hi);
                    return;
                }
                depth--;
                int j = split(axis, lo, hi);
                // Recurse into the smaller part, loop on the larger.
                if (j + 1 - lo < hi - (j + 1)) {
                    introsort(axis, lo, j + 1, depth);
                    lo = j + 1;
                } else {
                    introsort(axis, j + 1, hi, depth);
                    hi = j + 1;
                }
            }
            insertion(axis, lo, hi);
        }

        /**
         * Hoare's partition of at least three vertices around the median of the first, middle, and last. Returns
         * {@code j}, with {@code lo <= j < hi - 1}: everything up to {@code j} is at or before everything after it.
         */
        private int split(int axis, int lo, int hi) {
            int last = hi - 1;
            int mid = lo + ((last - lo) >>> 1);
            if (less(axis, mid, lo)) {
                swap(mid, lo);
            }
            if (less(axis, last, mid)) {
                swap(last, mid);
                if (less(axis, mid, lo)) {
                    swap(mid, lo);
                }
            }
            double pa = p[2 * mid + axis];
            double po = p[2 * mid + 1 - axis];
            int i = lo - 1;
            int j = hi;
            while (true) {
                do {
                    i++;
                } while (p[2 * i + axis] < pa || (p[2 * i + axis] == pa && p[2 * i + 1 - axis] < po));
                do {
                    j--;
                } while (p[2 * j + axis] > pa || (p[2 * j + axis] == pa && p[2 * j + 1 - axis] > po));
                if (i >= j) {
                    return j;
                }
                swap(i, j);
            }
        }

        private void insertion(int axis, int lo, int hi) {
            for (int i = lo + 1; i < hi; i++) {
                for (int j = i; j > lo && less(axis, j, j - 1); j--) {
                    swap(j, j - 1);
                }
            }
        }

        private void heapsort(int axis, int lo, int hi) {
            int n = hi - lo;
            for (int i = n / 2 - 1; i >= 0; i--) {
                siftdown(axis, lo, i, n);
            }
            for (int end = n - 1; end > 0; end--) {
                swap(lo, lo + end);
                siftdown(axis, lo, 0, end);
            }
        }

        private void siftdown(int axis, int lo, int node, int n) {
            while (true) {
                int child = 2 * node + 1;
                if (child >= n) {
                    return;
                }
                if (child + 1 < n && less(axis, lo + child, lo + child + 1)) {
                    child++;
                }
                if (!less(axis, lo + node, lo + child)) {
                    return;
                }
                swap(lo + node, lo + child);
                node = child;
            }
        }
    }

    /**
     * Vertices known only by their ranks: their places among all the vertices in the order of x-coordinate with y to
     * break ties.
     * <p>
     * When no two vertices are at the same place, the rank says everything that the original's sort asks about the
     * coordinates on axis 0, in a sixth of the space and with one comparison of integers.
     */
    static final class Ranks extends Keys {

        final int[] rank;
        private int pivot;

        Ranks(int[] rank) {
            this.rank = rank;
        }

        @Override
        void pivot(int i) {
            pivot = rank[i];
        }

        @Override
        boolean before(int axis, int i) {
            assert axis == 0;
            return rank[i] < pivot;
        }

        @Override
        boolean after(int axis, int i) {
            assert axis == 0;
            return rank[i] > pivot;
        }

        @Override
        boolean after(int axis, int i, int j) {
            assert axis == 0;
            return rank[i] > rank[j];
        }

        @Override
        void swap(int i, int j) {
            int t = rank[i];
            rank[i] = rank[j];
            rank[j] = t;
        }
    }

    /** The input vertices, in the order of their indices. */
    static Sites sites(Mesh m) {
        int n = m.invertices;
        Sites sites = new Sites(n);
        System.arraycopy(m.coords, 0, sites.p, 0, 2 * n);
        for (int i = 0; i < n; i++) {
            sites.id[i] = i;
        }
        sites.count = n;
        return sites;
    }

    /** The vertices in the order the triangulator takes them. */
    static final class Arrangement {

        /** One vertex for each distinct location. */
        final Sites sites;

        /**
         * The vertices left out because an earlier one in the sorted order is at the same place, in the order they
         * were met.
         */
        final Sites duplicates;

        /** The state the original's sort leaves the random number generator in. */
        final long seed;

        /** How many threads are left for the work that follows; one may still be busy finding the seed. */
        int threads;

        Arrangement(Sites sites, Sites duplicates, long seed) {
            this.sites = sites;
            this.duplicates = duplicates;
            this.seed = seed;
        }
    }

    /** Set by another thread, or by the collector, to say that the result of a sort is no longer wanted. */
    static final class Cancel {

        volatile boolean set;

        /** The object the result is for; the result is not wanted once it is gone. */
        @Nullable WeakReference<Object> owner;

        boolean requested() {
            WeakReference<Object> weak = owner;
            return set || (weak != null && weak.get() == null);
        }
    }

    /** The original's sorting procedures, with their random number generator. */
    static final class Shuffler {

        long seed;

        /** Set by another thread to say that the result is no longer wanted. */
        final @Nullable Cancel cancel;

        boolean cancelled;

        Shuffler(long seed, @Nullable Cancel cancel) {
            this.seed = seed;
            this.cancel = cancel;
        }

        /** Has the result stopped being wanted? Looked into once per large array, which is often enough. */
        boolean stopped(int arraysize) {
            if (!cancelled && arraysize >= 512) {
                Cancel cancel = this.cancel;
                cancelled = cancel != null && cancel.requested();
            }
            return cancelled;
        }

        /** {@code randomnation()} on this shuffler's generator. */
        private int randomnation(int choices) {
            seed = Mesh.nextseed(seed);
            return Mesh.choice(seed, choices);
        }

        /**
         * Sort an array of vertices (the {@code arraysize} items from {@code lo} on) by x-coordinate, using the
         * y-coordinate as a secondary key.
         * <p>
         * Uses quicksort. Randomized O(n log n) time. No, I did not make any of the usual quicksort mistakes.
         */
        void vertexsort(Keys sortarray, int lo, int arraysize) {
            if (arraysize == 2) {
                // Recursive base case.
                if (sortarray.after(0, lo, lo + 1)) {
                    sortarray.swap(lo, lo + 1);
                }
                return;
            }
            if (stopped(arraysize)) {
                return;
            }
            // Choose a random pivot to split the array.
            int pivot = randomnation(arraysize);
            // Split the array.
            sortarray.pivot(lo + pivot);
            long split = sortarray.partition(0, lo, arraysize);
            int left = high(split);
            int right = low(split);
            if (left > 1) {
                // Recursively sort the left subset.
                vertexsort(sortarray, lo, left);
            }
            if (right < arraysize - 2) {
                // Recursively sort the right subset.
                vertexsort(sortarray, lo + right + 1, arraysize - right - 1);
            }
        }

        /**
         * An order statistic algorithm, almost. Shuffles an array of vertices so that the first {@code median}
         * vertices occur lexicographically before the remaining vertices.
         * <p>
         * Uses the x-coordinate as the primary key if {@code axis == 0}; the y-coordinate if {@code axis == 1}. Very
         * similar to the {@code vertexsort()} procedure, but runs in randomized linear time.
         */
        void vertexmedian(Keys sortarray, int lo, int arraysize, int median, int axis) {
            if (arraysize == 2) {
                // Recursive base case.
                if (sortarray.after(axis, lo, lo + 1)) {
                    sortarray.swap(lo, lo + 1);
                }
                return;
            }
            if (stopped(arraysize)) {
                return;
            }
            // Choose a random pivot to split the array.
            int pivot = randomnation(arraysize);
            // Split the array.
            sortarray.pivot(lo + pivot);
            long split = sortarray.partition(axis, lo, arraysize);
            int left = high(split);
            int right = low(split);
            // Unlike in vertexsort(), at most one of the following conditionals is true.
            if (left > median) {
                // Recursively shuffle the left subset.
                vertexmedian(sortarray, lo, left, median, axis);
            }
            if (right < median - 1) {
                // Recursively shuffle the right subset.
                vertexmedian(sortarray, lo + right + 1, arraysize - right - 1, median - right - 1, axis);
            }
        }

        /**
         * Sorts the vertices as appropriate for the divide-and-conquer algorithm with alternating cuts.
         * <p>
         * Partitions by x-coordinate if {@code axis == 0}; by y-coordinate if {@code axis == 1}. For the base case,
         * subsets containing only two or three vertices are always sorted by x-coordinate.
         */
        void alternateaxes(Keys sortarray, int lo, int arraysize, int axis) {
            int divider = arraysize >> 1;
            if (arraysize <= 3) {
                // Recursive base case:  subsets of two or three vertices will be handled specially, and should always
                // be sorted by x-coordinate.
                axis = 0;
            }
            // Partition with a horizontal or vertical cut.
            vertexmedian(sortarray, lo, arraysize, divider, axis);
            // Recursively partition the subsets with a cross cut.
            if (arraysize - divider >= 2) {
                if (divider >= 2) {
                    alternateaxes(sortarray, lo, divider, 1 - axis);
                }
                alternateaxes(sortarray, lo + divider, arraysize - divider, 1 - axis);
            }
        }

        /** Re-sort an array of sorted vertices to accommodate alternating cuts. */
        void alternate(Keys sortarray, int lo, int i) {
            int divider = i >> 1;
            if (i - divider >= 2) {
                if (divider >= 2) {
                    alternateaxes(sortarray, lo, divider, 1);
                }
                alternateaxes(sortarray, lo + divider, i - divider, 1);
            }
        }
    }

    /**
     * Put the vertices in order as the original does: sort them, discard duplicates, and shuffle the rest for
     * alternating cuts (unless the {@code l} switch asks for vertical cuts only).
     * <p>
     * {@code seed} is the state of the random number generator beforehand. The sites are put in order in place.
     *
     * @return the arrangement, or null if {@code cancel} was set before the work was done
     */
    static @Nullable Arrangement arrangeExact(Sites sites, boolean dwyer, long seed, @Nullable Cancel cancel) {
        Shuffler shuffler = new Shuffler(seed, cancel);
        // Sort the vertices.
        if (sites.count >= 2) {
            shuffler.vertexsort(sites, 0, sites.count);
        }
        if (shuffler.cancelled) {
            return null;
        }
        // Discard duplicate vertices, which can really mess up the algorithm.
        Sites duplicates = new Sites(0);
        int i = 0;
        for (int j = 1; j < sites.count; j++) {
            if (sites.same(i, j)) {
                duplicates.add(sites.p[2 * j], sites.p[2 * j + 1], sites.id[j]);
            } else {
                i++;
                sites.p[2 * i] = sites.p[2 * j];
                sites.p[2 * i + 1] = sites.p[2 * j + 1];
                sites.id[i] = sites.id[j];
            }
        }
        sites.count = Math.min(sites.count, i + 1);
        if (dwyer) {
            // Re-sort the array of vertices to accommodate alternating cuts.
            shuffler.alternate(sites, 0, sites.count);
        }
        if (shuffler.cancelled) {
            return null;
        }
        return new Arrangement(sites, duplicates, shuffler.seed);
    }

    /** Note in {@code duplicate} whether two neighbors in a sorted run are equal. */
    private static void noteEqualNeighbors(Sites sorted, int lo, int count, AtomicBoolean duplicate) {
        if (hasEqualNeighbors(sorted, lo, count)) {
            duplicate.set(true);
        }
    }

    /** Are two neighbors in the run of {@code count} vertices from {@code lo} on at the same place? */
    static boolean hasEqualNeighbors(Sites sites, int lo, int count) {
        for (int i = lo + 1; i < lo + count; i++) {
            if (sites.same(i - 1, i)) {
                return true;
            }
        }
        return false;
    }

    /** The recursion of {@link #arrangeFast}, on the {@code count} vertices from {@code lo} on. */
    static void cut(
            Sites sites,
            int lo,
            int count,
            int axis,
            boolean dwyer,
            Budget budget,
            int grain,
            AtomicBoolean duplicate) {
        // Subsets of two or three vertices are sorted by x-coordinate. With vertical cuts only, everything is, so
        // larger subsets can be too.
        if (count <= (dwyer ? 3 : 48)) {
            sites.sort(0, lo, lo + count);
            noteEqualNeighbors(sites, lo, count, duplicate);
            return;
        }
        // Put the smaller half first.
        int divider = count >> 1;
        sites.select(axis, lo, lo + count, lo + divider);
        // Two vertices at the same place are equal in every order. If a cut falls between them, the one after it is
        // the first of its half, so the other is found by looking for its like before the cut. If no cut does, they
        // end up neighbors in a sorted subset.
        double[] p = sites.p;
        double firstx = p[2 * (lo + divider)];
        double firsty = p[2 * (lo + divider) + 1];
        boolean same = false;
        for (int i = lo; i < lo + divider; i++) {
            same |= p[2 * i] == firstx && p[2 * i + 1] == firsty;
        }
        if (same) {
            duplicate.set(true);
        }
        if (count >= 512 && duplicate.get()) {
            // The order is not going to be used.
            return;
        }
        int next = dwyer ? 1 - axis : axis;
        if (count >= grain && budget.take()) {
            forked(
                    budget,
                    () -> cut(sites, lo, divider, next, dwyer, budget, grain, duplicate),
                    () -> cut(sites, lo + divider, count - divider, next, dwyer, budget, grain, duplicate));
        } else {
            cut(sites, lo, divider, next, dwyer, budget, grain, duplicate);
            cut(sites, lo + divider, count - divider, next, dwyer, budget, grain, duplicate);
        }
    }

    /**
     * Put vertices that are all at different places in the order {@link #arrangeExact} would, without drawing random
     * numbers.
     *
     * @return false, leaving the vertices in no particular order, if two of them are at the same place
     */
    static boolean arrangeFast(Sites sites, boolean dwyer, int threads, int grain) {
        AtomicBoolean duplicate = new AtomicBoolean(false);
        cut(sites, 0, sites.count, 0, dwyer, new Budget(threads), grain, duplicate);
        return !duplicate.get();
    }

    /**
     * Sort the {@code count} vertices from {@code lo} on by the coordinate on {@code axis}, then by the other, on as
     * many threads as the budget allows. Runs of {@code piece} vertices or fewer are not divided among threads.
     */
    static void sortSites(Sites sites, int lo, int count, int axis, Budget budget, int piece) {
        if (count <= Math.max(piece, 2)) {
            sites.sort(axis, lo, lo + count);
            return;
        }
        int middle = count / 2;
        sites.select(axis, lo, lo + count, lo + middle);
        if (budget.take()) {
            forked(
                    budget,
                    () -> sortSites(sites, lo, middle, axis, budget, piece),
                    () -> sortSites(sites, lo + middle, count - middle, axis, budget, piece));
        } else {
            sortSites(sites, lo, middle, axis, budget, piece);
            sortSites(sites, lo + middle, count - middle, axis, budget, piece);
        }
    }

    /**
     * Vertices that are all at different places, known by their ranks: what it takes to find the state that the
     * original's sort leaves the random number generator in.
     * <p>
     * That state depends on how many random numbers the sort draws, which nothing short of going through its motions
     * will tell. But the motions depend only on how the vertices compare, so they can be gone through with small
     * integers in place of the coordinates, which is several times faster.
     */
    static final class Ranked {

        /** Each vertex's rank, in the order of the vertices' indices: what the original's sort starts from. */
        final Ranks unsorted;

        /**
         * The vertices in the order of rank, as rank and y-coordinate (see {@link Sites}): what the shuffle for
         * alternating cuts starts from. Empty if there is to be none.
         */
        final Sites sorted;

        /** {@code sorted} is all the vertices in the order of x-coordinate, with y to break ties. */
        Ranked(Sites sorted, boolean dwyer) {
            int n = sorted.count;
            int[] unsorted = new int[n];
            for (int rank = 0; rank < n; rank++) {
                unsorted[sorted.id[rank]] = rank;
            }
            this.unsorted = new Ranks(unsorted);
            if (dwyer) {
                this.sorted = new Sites(n);
                for (int rank = 0; rank < n; rank++) {
                    this.sorted.p[2 * rank] = rank;
                    this.sorted.p[2 * rank + 1] = sorted.p[2 * rank + 1];
                    this.sorted.id[rank] = rank;
                }
                this.sorted.count = n;
            } else {
                this.sorted = new Sites(0);
            }
        }

        /**
         * Go through the motions of the original's sort. {@code seed} is the state of the random number generator
         * beforehand.
         *
         * @return the state afterwards, or -1 if {@code cancel} was set before the work was done
         */
        long replay(long seed, @Nullable Cancel cancel) {
            Shuffler shuffler = new Shuffler(seed, cancel);
            if (unsorted.rank.length >= 2) {
                shuffler.vertexsort(unsorted, 0, unsorted.rank.length);
            }
            shuffler.alternate(sorted, 0, sorted.count);
            return shuffler.cancelled ? -1 : shuffler.seed;
        }

        /**
         * Go through the motions of the original's sort on this thread, and put the vertices in the order it leaves
         * them in. {@code sorted} is the vertices in the order of rank, as given to the constructor, and {@code seed}
         * the state of the random number generator beforehand.
         * <p>
         * The shuffle for alternating cuts makes the same swaps on the ranks as the original makes on the vertices, so
         * it leaves the ranks in the original's order, and the order comes with the seed.
         *
         * @return the vertices in order, with no duplicates, and the state of the generator afterwards
         */
        Arrangement arrange(Sites sorted, long seed) {
            Shuffler shuffler = new Shuffler(seed, null);
            if (unsorted.rank.length >= 2) {
                shuffler.vertexsort(unsorted, 0, unsorted.rank.length);
            }
            if (this.sorted.count == 0) {
                // Vertical cuts only: the sorted order is the order.
                return new Arrangement(sorted, new Sites(0), shuffler.seed);
            }
            shuffler.alternate(this.sorted, 0, this.sorted.count);
            int n = this.sorted.count;
            Sites arranged = new Sites(n);
            for (int i = 0; i < n; i++) {
                int rank = this.sorted.id[i];
                arranged.p[2 * i] = sorted.p[2 * rank];
                arranged.p[2 * i + 1] = sorted.p[2 * rank + 1];
                arranged.id[i] = sorted.id[rank];
            }
            arranged.count = n;
            return new Arrangement(arranged, new Sites(0), shuffler.seed);
        }
    }

    /** The work of the thread that goes through the original's sort. */
    private static final class ReplayTask implements Runnable {

        private @Nullable Ranked ranked;
        private final long seed;
        private final Cancel cancel;
        /** The seed found, or -1; read after the thread has ended. */
        private long result = -1;
        private @Nullable Throwable failure;

        ReplayTask(Ranked ranked, long seed, Cancel cancel) {
            this.ranked = ranked;
            this.seed = seed;
            this.cancel = cancel;
        }

        @Override
        public void run() {
            try {
                Ranked work = ranked;
                if (work != null) {
                    result = work.replay(seed, cancel);
                }
            } catch (Throwable t) {
                failure = t;
            } finally {
                // The ranks are not needed any more, though the seed may wait a while to be collected.
                ranked = null;
            }
        }
    }

    /**
     * The original's sort being gone through on another thread.
     * <p>
     * The Rust port cancels and joins the thread when the replay is dropped. Here the thread holds the replay only
     * weakly and stops at its next look at the cancel flag once the replay has been collected, so that a seed nobody
     * can ask for any more is not worked on for long.
     */
    static final class Replay {

        private final Thread thread;
        private final ReplayTask task;
        private final Cancel cancel;

        private Replay(Thread thread, ReplayTask task, Cancel cancel) {
            this.thread = thread;
            this.task = task;
            this.cancel = cancel;
        }

        /** Start, if a thread can be had. */
        static @Nullable Replay start(Ranked ranked, long seed) {
            Cancel cancel = new Cancel();
            ReplayTask task = new ReplayTask(ranked, seed, cancel);
            Thread thread = new Thread(task, "triangle-seed-replay");
            thread.setDaemon(true);
            Replay replay = new Replay(thread, task, cancel);
            cancel.owner = new WeakReference<>(replay);
            return DivConq.start(thread) ? replay : null;
        }

        /**
         * Wait for the state the sort leaves the random number generator in, however often this thread is interrupted.
         *
         * @return the seed, or -1 if the sort was cancelled or failed, in which case the caller works it out itself
         */
        long finish() {
            joinUninterruptibly(thread);
            ReplayTask task = this.task;
            return task.failure == null ? task.result : -1;
        }

        /** Ask the thread to stop, and wait for it: what the Rust port does when the replay is dropped. */
        void cancel() {
            cancel.set = true;
            joinUninterruptibly(thread);
        }
    }

    /**
     * How the state of the random number generator is to be found when the vertices were put in order by
     * {@link #arrangeFast}.
     * <p>
     * Only point location draws random numbers after the sort: when a hole or region point is looked for, and when a
     * segment is inserted whose endpoint has no triangle on record any more.
     */
    interface PendingSeed {

        /** The seed the original's sort would have left. */
        long resolve(Mesh m);

        /** Stop any work on the seed, which is not going to be wanted: what the Rust port does when it is dropped. */
        void discard();
    }

    /**
     * The state the original's sort leaves the generator in, found by running the sort on this thread. {@code seed} is
     * the state before the sort.
     */
    static long exactSeed(Mesh m, boolean dwyer, long seed) {
        Arrangement exact = arrangeExact(sites(m), dwyer, seed, null);
        return exact == null ? seed : exact.seed;
    }

    /**
     * Nothing is working on the seed: the original's sort is run when the seed is first wanted. {@code seed} is the
     * state before the sort.
     */
    static final class Idle implements PendingSeed {

        final boolean dwyer;
        final long seed;

        Idle(boolean dwyer, long seed) {
            this.dwyer = dwyer;
            this.seed = seed;
        }

        @Override
        public long resolve(Mesh m) {
            return exactSeed(m, dwyer, seed);
        }

        @Override
        public void discard() {}
    }

    /**
     * Another thread is going through the original's sort. Should it fail or be cancelled, the sort is run on the
     * thread that wants the seed instead, so the seed resolved is always the original's.
     */
    static final class Running implements PendingSeed {

        final Replay replay;
        final boolean dwyer;
        final long seed;

        Running(Replay replay, boolean dwyer, long seed) {
            this.replay = replay;
            this.dwyer = dwyer;
            this.seed = seed;
        }

        @Override
        public long resolve(Mesh m) {
            long running = replay.finish();
            return running >= 0 ? running : exactSeed(m, dwyer, seed);
        }

        @Override
        public void discard() {
            replay.cancel();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Triangulating
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * What every subproblem of one triangulation shares, and the methods of {@link Mesh} that the triangulator needs.
     * <p>
     * The subproblems write into disjoint ranges of the triangle arena, so they may run on different threads.
     */
    static final class Job {

        /**
         * The coordinates of the vertices in order. While the triangles are being made, a vertex is known by its place
         * in this order.
         */
        final double[] xy;

        /** The triangle arena, {@link Mesh#tri}. */
        final int[] tri;

        final Behavior b;
        final Budget budget;
        final int grain;

        Job(double[] xy, int[] tri, Behavior b, Budget budget, int grain) {
            this.xy = xy;
            this.tri = tri;
            this.b = b;
            this.budget = budget;
            this.grain = grain;
        }

        /** A fresh triangle in arena slot {@code slot}, with orientation zero. */
        private int maketriangle(int slot) {
            int at = Mesh.TRI_STRIDE * slot;
            tri[at] = 0;
            tri[at + 1] = 0;
            tri[at + 2] = 0;
            tri[at + Mesh.CORNERS] = Mesh.NONE;
            tri[at + Mesh.CORNERS + 1] = Mesh.NONE;
            tri[at + Mesh.CORNERS + 2] = Mesh.NONE;
            return Mesh.otri(slot, 0);
        }

        private int sym(int otri) {
            return tri[Mesh.TRI_STRIDE * (otri >>> 2) + (otri & 3)];
        }

        private int org(int otri) {
            return tri[Mesh.TRI_STRIDE * (otri >>> 2) + Mesh.CORNERS + Mesh.plus1mod3(otri & 3)];
        }

        private int dest(int otri) {
            return tri[Mesh.TRI_STRIDE * (otri >>> 2) + Mesh.CORNERS + Mesh.minus1mod3(otri & 3)];
        }

        private int apex(int otri) {
            return tri[Mesh.TRI_STRIDE * (otri >>> 2) + Mesh.CORNERS + (otri & 3)];
        }

        private void setorg(int otri, int vertex) {
            tri[Mesh.TRI_STRIDE * (otri >>> 2) + Mesh.CORNERS + Mesh.plus1mod3(otri & 3)] = vertex;
        }

        private void setdest(int otri, int vertex) {
            tri[Mesh.TRI_STRIDE * (otri >>> 2) + Mesh.CORNERS + Mesh.minus1mod3(otri & 3)] = vertex;
        }

        private void setapex(int otri, int vertex) {
            tri[Mesh.TRI_STRIDE * (otri >>> 2) + Mesh.CORNERS + (otri & 3)] = vertex;
        }

        private void bond(int otri1, int otri2) {
            tri[Mesh.TRI_STRIDE * (otri1 >>> 2) + (otri1 & 3)] = otri2;
            tri[Mesh.TRI_STRIDE * (otri2 >>> 2) + (otri2 & 3)] = otri1;
        }

        /** The x-coordinate of the vertex at a place in the order. */
        private double x(int vertex) {
            return xy[2 * vertex];
        }

        /** The y-coordinate of the vertex at a place in the order. */
        private double y(int vertex) {
            return xy[2 * vertex + 1];
        }

        private double counterclockwise(int pa, int pb, int pc) {
            return Predicates.counterclockwise(b, x(pa), y(pa), x(pb), y(pb), x(pc), y(pc));
        }

        private double incircle(int pa, int pb, int pc, int pd) {
            return Predicates.incircle(b, x(pa), y(pa), x(pb), y(pb), x(pc), y(pc), x(pd), y(pd));
        }

        /**
         * Merge two adjacent Delaunay triangulations into a single Delaunay triangulation.
         * <p>
         * This is similar to the algorithm given by Guibas and Stolfi, but uses a triangle-based, rather than
         * edge-based, data structure.
         * <p>
         * The algorithm walks up the gap between the two triangulations, knitting them together. As they are merged,
         * some of their bounding triangles are converted into real triangles of the triangulation. The procedure pulls
         * each hull's bounding triangles apart, then knits them together like the teeth of two gears. The Delaunay
         * property determines, at each step, whether the next "tooth" is a bounding triangle of the left hull or the
         * right. When a bounding triangle becomes real, its apex is changed from NULL to a real vertex.
         * <p>
         * Only two new triangles need to be allocated, in slots {@code next} and {@code next + 1}. These become new
         * bounding triangles at the top and bottom of the seam. They are used to connect the remaining bounding
         * triangles (those that have not been converted into real triangles) into a single fan.
         * <p>
         * On entry, {@code farleft} and {@code innerleft} are bounding triangles of the left triangulation. The origin
         * of {@code farleft} is the leftmost vertex, and the destination of {@code innerleft} is the rightmost vertex
         * of the triangulation. Similarly, {@code innerright} and {@code farright} are bounding triangles of the right
         * triangulation. The origin of {@code innerright} and destination of {@code farright} are the leftmost and
         * rightmost vertices.
         * <p>
         * On completion, the origin of {@code farleft} is the leftmost vertex of the merged triangulation, and the
         * destination of {@code farright} is the rightmost vertex.
         *
         * @return {@code farleft} and {@code farright}, packed by {@link #pack}
         */
        long mergehulls(int next, int farleft, int innerleft, int innerright, int farright, int axis) {
            boolean dwyer = b.dwyer;
            int innerleftdest = dest(innerleft);
            int innerleftapex = apex(innerleft);
            int innerrightorg = org(innerright);
            int innerrightapex = apex(innerright);
            // Special treatment for horizontal cuts.
            if (dwyer && axis == 1) {
                int farleftpt = org(farleft);
                int farleftapex = apex(farleft);
                int farrightpt = dest(farright);
                // The pointers to the extremal vertices are shifted to point to the topmost and bottommost vertex of
                // each hull, rather than the leftmost and rightmost vertices.
                while (y(farleftapex) < y(farleftpt)) {
                    farleft = Mesh.lnext(farleft);
                    farleft = sym(farleft);
                    farleftpt = farleftapex;
                    farleftapex = apex(farleft);
                }
                int checkedge = sym(innerleft);
                int checkvertex = apex(checkedge);
                while (y(checkvertex) > y(innerleftdest)) {
                    innerleft = Mesh.lnext(checkedge);
                    innerleftapex = innerleftdest;
                    innerleftdest = checkvertex;
                    checkedge = sym(innerleft);
                    checkvertex = apex(checkedge);
                }
                while (y(innerrightapex) < y(innerrightorg)) {
                    innerright = Mesh.lnext(innerright);
                    innerright = sym(innerright);
                    innerrightorg = innerrightapex;
                    innerrightapex = apex(innerright);
                }
                checkedge = sym(farright);
                checkvertex = apex(checkedge);
                while (y(checkvertex) > y(farrightpt)) {
                    farright = Mesh.lnext(checkedge);
                    farrightpt = checkvertex;
                    checkedge = sym(farright);
                    checkvertex = apex(checkedge);
                }
            }
            // Find a line tangent to and below both hulls.
            while (true) {
                boolean changemade = false;
                // Make innerleftdest the "bottommost" vertex of the left hull.
                if (counterclockwise(innerleftdest, innerleftapex, innerrightorg) > 0.0) {
                    innerleft = Mesh.lprev(innerleft);
                    innerleft = sym(innerleft);
                    innerleftdest = innerleftapex;
                    innerleftapex = apex(innerleft);
                    changemade = true;
                }
                // Make innerrightorg the "bottommost" vertex of the right hull.
                if (counterclockwise(innerrightapex, innerrightorg, innerleftdest) > 0.0) {
                    innerright = Mesh.lnext(innerright);
                    innerright = sym(innerright);
                    innerrightorg = innerrightapex;
                    innerrightapex = apex(innerright);
                    changemade = true;
                }
                if (!changemade) {
                    break;
                }
            }
            // Find the two candidates to be the next "gear tooth."
            int leftcand = sym(innerleft);
            int rightcand = sym(innerright);
            // Create the bottom new bounding triangle.
            int baseedge = maketriangle(next++);
            // Connect it to the bounding boxes of the left and right triangulations.
            bond(baseedge, innerleft);
            baseedge = Mesh.lnext(baseedge);
            bond(baseedge, innerright);
            baseedge = Mesh.lnext(baseedge);
            setorg(baseedge, innerrightorg);
            setdest(baseedge, innerleftdest);
            // Apex is intentionally left NULL.
            // Fix the extreme triangles if necessary.
            int farleftpt = org(farleft);
            if (innerleftdest == farleftpt) {
                farleft = Mesh.lnext(baseedge);
            }
            int farrightpt = dest(farright);
            if (innerrightorg == farrightpt) {
                farright = Mesh.lprev(baseedge);
            }
            // The vertices of the current knitting edge.
            int lowerleft = innerleftdest;
            int lowerright = innerrightorg;
            // The candidate vertices for knitting.
            int upperleft = apex(leftcand);
            int upperright = apex(rightcand);
            // Walk up the gap between the two triangulations, knitting them together.
            while (true) {
                // Have we reached the top?  (This isn't quite the right question, because even though the left
                // triangulation might seem finished now, moving up on the right triangulation might reveal a new
                // vertex of the left triangulation.  And vice-versa.)
                boolean leftfinished = counterclockwise(upperleft, lowerleft, lowerright) <= 0.0;
                boolean rightfinished = counterclockwise(upperright, lowerleft, lowerright) <= 0.0;
                if (leftfinished && rightfinished) {
                    // Create the top new bounding triangle.
                    int nextedge = maketriangle(next);
                    setorg(nextedge, lowerleft);
                    setdest(nextedge, lowerright);
                    // Apex is intentionally left NULL.
                    // Connect it to the bounding boxes of the two triangulations.
                    bond(nextedge, baseedge);
                    nextedge = Mesh.lnext(nextedge);
                    bond(nextedge, rightcand);
                    nextedge = Mesh.lnext(nextedge);
                    bond(nextedge, leftcand);
                    // Special treatment for horizontal cuts.
                    if (dwyer && axis == 1) {
                        farleftpt = org(farleft);
                        farrightpt = dest(farright);
                        int farrightapex = apex(farright);
                        int checkedge = sym(farleft);
                        int checkvertex = apex(checkedge);
                        // The pointers to the extremal vertices are restored to the leftmost and rightmost vertices
                        // (rather than topmost and bottommost).
                        while (x(checkvertex) < x(farleftpt)) {
                            farleft = Mesh.lprev(checkedge);
                            farleftpt = checkvertex;
                            checkedge = sym(farleft);
                            checkvertex = apex(checkedge);
                        }
                        while (x(farrightapex) > x(farrightpt)) {
                            farright = Mesh.lprev(farright);
                            farright = sym(farright);
                            farrightpt = farrightapex;
                            farrightapex = apex(farright);
                        }
                    }
                    return pack(farleft, farright);
                }
                // Consider eliminating edges from the left triangulation.
                if (!leftfinished) {
                    // What vertex would be exposed if an edge were deleted?
                    int nextedge = Mesh.lprev(leftcand);
                    nextedge = sym(nextedge);
                    int nextapex = apex(nextedge);
                    // If nextapex is NULL, then no vertex would be exposed; the triangulation would have been eaten
                    // right through.
                    if (nextapex != Mesh.NONE) {
                        // Check whether the edge is Delaunay.
                        boolean badedge = incircle(lowerleft, lowerright, upperleft, nextapex) > 0.0;
                        while (badedge) {
                            // Eliminate the edge with an edge flip.  As a result, the left triangulation will have
                            // one more boundary triangle.
                            nextedge = Mesh.lnext(nextedge);
                            int topcasing = sym(nextedge);
                            nextedge = Mesh.lnext(nextedge);
                            int sidecasing = sym(nextedge);
                            bond(nextedge, topcasing);
                            bond(leftcand, sidecasing);
                            leftcand = Mesh.lnext(leftcand);
                            int outercasing = sym(leftcand);
                            nextedge = Mesh.lprev(nextedge);
                            bond(nextedge, outercasing);
                            // Correct the vertices to reflect the edge flip.
                            setorg(leftcand, lowerleft);
                            setdest(leftcand, Mesh.NONE);
                            setapex(leftcand, nextapex);
                            setorg(nextedge, Mesh.NONE);
                            setdest(nextedge, upperleft);
                            setapex(nextedge, nextapex);
                            // Consider the newly exposed vertex.
                            upperleft = nextapex;
                            // What vertex would be exposed if another edge were deleted?
                            nextedge = sidecasing;
                            nextapex = apex(nextedge);
                            if (nextapex != Mesh.NONE) {
                                // Check whether the edge is Delaunay.
                                badedge = incircle(lowerleft, lowerright, upperleft, nextapex) > 0.0;
                            } else {
                                // Avoid eating right through the triangulation.
                                badedge = false;
                            }
                        }
                    }
                }
                // Consider eliminating edges from the right triangulation.
                if (!rightfinished) {
                    // What vertex would be exposed if an edge were deleted?
                    int nextedge = Mesh.lnext(rightcand);
                    nextedge = sym(nextedge);
                    int nextapex = apex(nextedge);
                    // If nextapex is NULL, then no vertex would be exposed; the triangulation would have been eaten
                    // right through.
                    if (nextapex != Mesh.NONE) {
                        // Check whether the edge is Delaunay.
                        boolean badedge = incircle(lowerleft, lowerright, upperright, nextapex) > 0.0;
                        while (badedge) {
                            // Eliminate the edge with an edge flip.  As a result, the right triangulation will have
                            // one more boundary triangle.
                            nextedge = Mesh.lprev(nextedge);
                            int topcasing = sym(nextedge);
                            nextedge = Mesh.lprev(nextedge);
                            int sidecasing = sym(nextedge);
                            bond(nextedge, topcasing);
                            bond(rightcand, sidecasing);
                            rightcand = Mesh.lprev(rightcand);
                            int outercasing = sym(rightcand);
                            nextedge = Mesh.lnext(nextedge);
                            bond(nextedge, outercasing);
                            // Correct the vertices to reflect the edge flip.
                            setorg(rightcand, Mesh.NONE);
                            setdest(rightcand, lowerright);
                            setapex(rightcand, nextapex);
                            setorg(nextedge, upperright);
                            setdest(nextedge, Mesh.NONE);
                            setapex(nextedge, nextapex);
                            // Consider the newly exposed vertex.
                            upperright = nextapex;
                            // What vertex would be exposed if another edge were deleted?
                            nextedge = sidecasing;
                            nextapex = apex(nextedge);
                            if (nextapex != Mesh.NONE) {
                                // Check whether the edge is Delaunay.
                                badedge = incircle(lowerleft, lowerright, upperright, nextapex) > 0.0;
                            } else {
                                // Avoid eating right through the triangulation.
                                badedge = false;
                            }
                        }
                    }
                }
                if (leftfinished
                        || (!rightfinished && incircle(upperleft, lowerleft, lowerright, upperright) > 0.0)) {
                    // Knit the triangulations, adding an edge from `lowerleft` to `upperright`.
                    bond(baseedge, rightcand);
                    baseedge = Mesh.lprev(rightcand);
                    setdest(baseedge, lowerleft);
                    lowerright = upperright;
                    rightcand = sym(baseedge);
                    upperright = apex(rightcand);
                } else {
                    // Knit the triangulations, adding an edge from `upperleft` to `lowerright`.
                    bond(baseedge, leftcand);
                    baseedge = Mesh.lnext(leftcand);
                    setorg(baseedge, lowerright);
                    lowerleft = upperleft;
                    leftcand = sym(baseedge);
                    upperleft = apex(leftcand);
                }
            }
        }

        /**
         * The triangulation of two vertices is an edge. An edge is represented by two bounding triangles, in slots
         * {@code base} and {@code base + 1}.
         *
         * @return {@code farleft} and {@code farright}, packed by {@link #pack}
         */
        long edge(int base, int sortarray0, int sortarray1) {
            int farleft = maketriangle(base);
            setorg(farleft, sortarray0);
            setdest(farleft, sortarray1);
            // The apex is intentionally left NULL.
            int farright = maketriangle(base + 1);
            setorg(farright, sortarray1);
            setdest(farright, sortarray0);
            // The apex is intentionally left NULL.
            bond(farleft, farright);
            farleft = Mesh.lprev(farleft);
            farright = Mesh.lnext(farright);
            bond(farleft, farright);
            farleft = Mesh.lprev(farleft);
            farright = Mesh.lnext(farright);
            bond(farleft, farright);
            // Ensure that the origin of `farleft` is sortarray[0].
            farleft = Mesh.lprev(farright);
            return pack(farleft, farright);
        }

        /**
         * The triangulation of three vertices is either a triangle (with three bounding triangles) or two edges (with
         * four bounding triangles). In either case, four triangles are created, in slots {@code base} to
         * {@code base + 3}.
         *
         * @return {@code farleft} and {@code farright}, packed by {@link #pack}
         */
        long triple(int base, int sortarray0, int sortarray1, int sortarray2) {
            int midtri = maketriangle(base);
            int tri1 = maketriangle(base + 1);
            int tri2 = maketriangle(base + 2);
            int tri3 = maketriangle(base + 3);
            double area = counterclockwise(sortarray0, sortarray1, sortarray2);
            int farleft;
            int farright;
            if (area == 0.0) {
                // Three collinear vertices; the triangulation is two edges.
                setorg(midtri, sortarray0);
                setdest(midtri, sortarray1);
                setorg(tri1, sortarray1);
                setdest(tri1, sortarray0);
                setorg(tri2, sortarray2);
                setdest(tri2, sortarray1);
                setorg(tri3, sortarray1);
                setdest(tri3, sortarray2);
                // All apices are intentionally left NULL.
                bond(midtri, tri1);
                bond(tri2, tri3);
                midtri = Mesh.lnext(midtri);
                tri1 = Mesh.lprev(tri1);
                tri2 = Mesh.lnext(tri2);
                tri3 = Mesh.lprev(tri3);
                bond(midtri, tri3);
                bond(tri1, tri2);
                midtri = Mesh.lnext(midtri);
                tri1 = Mesh.lprev(tri1);
                tri2 = Mesh.lnext(tri2);
                tri3 = Mesh.lprev(tri3);
                bond(midtri, tri1);
                bond(tri2, tri3);
                // Ensure that the origin of `farleft` is sortarray[0].
                farleft = tri1;
                // Ensure that the destination of `farright` is sortarray[2].
                farright = tri2;
            } else {
                // The three vertices are not collinear; the triangulation is one triangle, namely `midtri`.
                setorg(midtri, sortarray0);
                setdest(tri1, sortarray0);
                setorg(tri3, sortarray0);
                // Apices of tri1, tri2, and tri3 are left NULL.
                if (area > 0.0) {
                    // The vertices are in counterclockwise order.
                    setdest(midtri, sortarray1);
                    setorg(tri1, sortarray1);
                    setdest(tri2, sortarray1);
                    setapex(midtri, sortarray2);
                    setorg(tri2, sortarray2);
                    setdest(tri3, sortarray2);
                } else {
                    // The vertices are in clockwise order.
                    setdest(midtri, sortarray2);
                    setorg(tri1, sortarray2);
                    setdest(tri2, sortarray2);
                    setapex(midtri, sortarray1);
                    setorg(tri2, sortarray1);
                    setdest(tri3, sortarray1);
                }
                // The topology does not depend on how the vertices are ordered.
                bond(midtri, tri1);
                midtri = Mesh.lnext(midtri);
                bond(midtri, tri2);
                midtri = Mesh.lnext(midtri);
                bond(midtri, tri3);
                tri1 = Mesh.lprev(tri1);
                tri2 = Mesh.lnext(tri2);
                bond(tri1, tri2);
                tri1 = Mesh.lprev(tri1);
                tri3 = Mesh.lprev(tri3);
                bond(tri1, tri3);
                tri2 = Mesh.lnext(tri2);
                tri3 = Mesh.lprev(tri3);
                bond(tri2, tri3);
                // Ensure that the origin of `farleft` is sortarray[0].
                farleft = tri1;
                // Ensure that the destination of `farright` is sortarray[2].
                if (area > 0.0) {
                    farright = tri2;
                } else {
                    farright = Mesh.lnext(farleft);
                }
            }
            return pack(farleft, farright);
        }
    }

    /**
     * Recursively form a Delaunay triangulation by the divide-and-conquer method.
     * <p>
     * Recursively breaks down the problem into smaller pieces, which are knitted together by {@code mergehulls()}. The
     * base cases (problems of two or three vertices) are handled specially here.
     * <p>
     * The vertices are those at the {@code count} places from {@code first} on, and their {@code 2 * count - 2}
     * triangles are the arena slots from {@code base} on.
     *
     * @return {@code farleft} and {@code farright}, packed by {@link #pack}: bounding triangles such that the origin of
     *     {@code farleft} is the leftmost vertex (breaking ties by choosing the highest leftmost vertex), and the
     *     destination of {@code farright} is the rightmost vertex (breaking ties by choosing the lowest rightmost
     *     vertex)
     */
    static long divconqrecurse(Job job, int base, int first, int count, int axis) {
        if (count == 2) {
            return job.edge(base, first, first + 1);
        } else if (count == 3) {
            return job.triple(base, first, first + 1, first + 2);
        } else {
            // Split the vertices in half.
            int divider = count >> 1;
            int leftsize = 2 * divider - 2;
            int rightsize = 2 * (count - divider) - 2;
            // Recursively triangulate each half.
            int rightbase = base + leftsize;
            int rightfirst = first + divider;
            int cross = 1 - axis;
            long left;
            long right;
            if (count >= job.grain && job.budget.take()) {
                long[] halves = new long[2];
                forked(
                        job.budget,
                        () -> halves[0] = divconqrecurse(job, base, first, divider, cross),
                        () -> halves[1] = divconqrecurse(job, rightbase, rightfirst, count - divider, cross));
                left = halves[0];
                right = halves[1];
            } else {
                left = divconqrecurse(job, base, first, divider, cross);
                right = divconqrecurse(job, rightbase, rightfirst, count - divider, cross);
            }
            // Merge the two triangulations into one.
            int next = rightbase + rightsize;
            return job.mergehulls(next, high(left), low(left), high(right), low(right), axis);
        }
    }

    /** Remove the bounding box triangles and count the convex hull edges. */
    static int removeghosts(Mesh m, Behavior b, int startghost) {
        // Find an edge on the convex hull to start point location from.
        int searchedge = Mesh.lprev(startghost);
        searchedge = m.sym(searchedge);
        m.setdummytri0(searchedge);
        // Remove the bounding box and count the convex hull edges.
        int dissolveedge = startghost;
        int hullsize = 0;
        while (true) {
            hullsize++;
            int deadtriangle = Mesh.lnext(dissolveedge);
            dissolveedge = Mesh.lprev(dissolveedge);
            dissolveedge = m.sym(dissolveedge);
            // If no PSLG is involved, set the boundary markers of all the vertices on the convex hull. If a PSLG is
            // used, this step is done later.
            // Watch out for the case where all the input vertices are collinear.
            if (!b.poly && Mesh.tri(dissolveedge) != Mesh.DUMMYTRI) {
                int markorg = m.org(dissolveedge);
                if (m.vertexmark(markorg) == 0) {
                    m.setvertexmark(markorg, 1);
                }
            }
            // Remove a bounding triangle from a convex hull triangle.
            m.dissolve(dissolveedge);
            // Find the next bounding triangle.
            dissolveedge = m.sym(deadtriangle);
            // Delete the bounding triangle.
            m.triangledealloc(Mesh.tri(deadtriangle));
            if (dissolveedge == startghost) {
                break;
            }
        }
        return hullsize;
    }

    /**
     * Put the vertices in the order the triangulator takes them, and see to the random number generator.
     * <p>
     * Also sets in the arrangement how many of the {@code threads} are left for the work that follows; one may still
     * be busy finding the seed.
     */
    static Arrangement arrange(Mesh m, Behavior b, boolean needseed, int threads, int grain) {
        long seed = m.seed();
        Sites unsorted = sites(m);
        int count = unsorted.count;
        if (count < grain) {
            threads = 1;
        }
        if (needseed && threads == 1) {
            // The original's sort has to be gone through for the seed, and nothing else can be done in the meantime.
            // Going through it with ranks in place of the coordinates, after an ordinary sort for the ranks, takes
            // less time than running it on the coordinates, and gives the order as well.
            Sites xs = unsorted;
            xs.sort(0, 0, count);
            if (hasEqualNeighbors(xs, 0, count)) {
                // Two vertices are at the same place.
                return exact(m, b, seed, threads);
            }
            Arrangement arranged = new Ranked(xs, b.dwyer).arrange(xs, seed);
            m.setseed(arranged.seed);
            arranged.threads = 1;
            return arranged;
        }
        if (!needseed) {
            Sites sorted = unsorted;
            if (arrangeFast(sorted, b.dwyer, threads, grain)) {
                m.deferseed(new Idle(b.dwyer, seed));
                Arrangement arranged = new Arrangement(sorted, new Sites(0), seed);
                arranged.threads = threads;
                return arranged;
            }
            // Two vertices are at the same place.
            return exact(m, b, seed, threads);
        }
        // The seed is wanted, and there are threads to find it with while the triangulation goes on. Sort the
        // vertices for their ranks.
        int piece = (int) Math.max(count / (4L * threads), grain);
        Sites xs = unsorted;
        sortSites(xs, 0, count, 0, new Budget(threads), piece);
        if (hasEqualNeighbors(xs, 0, count)) {
            // Two vertices are at the same place.
            return exact(m, b, seed, threads);
        }
        Ranked ranked = new Ranked(xs, b.dwyer);
        Replay replay = Replay.start(ranked, seed);
        int left = replay != null ? threads - 1 : threads;
        if (b.dwyer) {
            // The sorted order is the order before the shuffle.
            AtomicBoolean duplicate = new AtomicBoolean(false);
            cut(xs, 0, count, 0, true, new Budget(left), grain, duplicate);
        }
        m.deferseed(replay != null ? new Running(replay, b.dwyer, seed) : new Idle(b.dwyer, seed));
        Arrangement arranged = new Arrangement(xs, new Sites(0), seed);
        arranged.threads = left;
        return arranged;
    }

    /** The original's procedure, on a fresh copy of the vertices: the {@code exact} closure of the Rust port. */
    private static Arrangement exact(Mesh m, Behavior b, long seed, int threads) {
        Arrangement exact = arrangeExact(sites(m), b.dwyer, seed, null);
        if (exact == null) {
            throw new IllegalStateException("nothing cancels a sort on this thread");
        }
        m.setseed(exact.seed);
        exact.threads = threads;
        return exact;
    }

    /**
     * Form a Delaunay triangulation by the divide-and-conquer method.
     * <p>
     * Sorts the vertices, calls a recursive procedure to triangulate them, and removes the bounding box, setting
     * boundary markers as appropriate.
     */
    static int divconqdelaunay(Mesh m, Behavior b, boolean needseed) {
        int grain = Math.max(GRAIN.get(), 4);

        Arrangement arrangement = arrange(m, b, needseed, threads(b), grain);
        Sites sites = arrangement.sites;
        Sites duplicates = arrangement.duplicates;
        int threads = arrangement.threads;
        for (int i = 0; i < duplicates.count; i++) {
            if (!b.quiet) {
                System.out.println("Warning:  A duplicate vertex at (" + duplicates.p[2 * i] + ", "
                        + duplicates.p[2 * i + 1] + ") appeared and was ignored.");
            }
            m.setvertextype(duplicates.id[i], Mesh.UNDEADVERTEX);
            m.undeads++;
        }
        int count = sites.count;
        if (count < 2) {
            // A single distinct vertex cannot be divided; the C original recursed without end here.
            throw TriangleException.identicalVertices();
        }

        // Form the Delaunay triangulation.
        int base = m.maketriangles(2 * count - 2);
        Job job = new Job(sites.p, m.tri, b, new Budget(threads), grain);
        long hull = divconqrecurse(job, base, 0, count, 0);
        int hullleft = high(hull);

        // Name each triangle's vertices by their indices in the mesh.
        int[] tri = m.tri;
        int[] ids = sites.id;
        int slots = 2 * count - 2;
        int pieces = slots >= grain ? threads : 1;
        inPieces(base, base + slots, pieces, (from, to) -> {
            for (int at = Mesh.TRI_STRIDE * from + Mesh.CORNERS; at < Mesh.TRI_STRIDE * to; at += Mesh.TRI_STRIDE) {
                for (int corner = at; corner < at + 3; corner++) {
                    int vertex = tri[corner];
                    if (vertex != Mesh.NONE) {
                        tri[corner] = ids[vertex];
                    }
                }
            }
        });

        return removeghosts(m, b, hullleft);
    }

    /**
     * Form a Delaunay triangulation of the input vertices; returns the number of edges on the convex hull.
     * <p>
     * {@code needseed} says whether random numbers are likely to be drawn later. It affects only how the work is
     * arranged, not the result.
     */
    static int delaunay(Mesh m, Behavior b, boolean needseed) {
        m.eextras = 0;
        m.initializetrisubpools(b);

        if (!b.quiet) {
            System.out.println("Constructing Delaunay triangulation by divide-and-conquer method.");
        }
        int hulledges = divconqdelaunay(m, b, needseed);

        if (m.triangles.items == 0) {
            // The input vertices were all collinear, so there are no triangles.
            return 0;
        } else {
            return hulledges;
        }
    }
}
