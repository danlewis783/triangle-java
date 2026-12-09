package com.example.placeholder.triangle.impl.java25;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class DivConqTest {

    private static Mesh meshWith(double[][] points) {
        Mesh m = new Mesh();
        m.nextras = 0;
        double[] coords = new double[2 * points.length];
        for (int i = 0; i < points.length; i++) {
            coords[2 * i] = points[i][0];
            coords[2 * i + 1] = points[i][1];
        }
        m.inputvertices(coords, points.length, null, null);
        m.invertices = points.length;
        return m;
    }

    private static DivConq.Sites sitesOf(double[][] points) {
        DivConq.Sites sites = new DivConq.Sites(points.length);
        for (int i = 0; i < points.length; i++) {
            sites.p[2 * i] = points[i][0];
            sites.p[2 * i + 1] = points[i][1];
            sites.id[i] = i;
        }
        sites.count = points.length;
        return sites;
    }

    private static DivConq.Sites copy(DivConq.Sites sites) {
        DivConq.Sites copy = new DivConq.Sites(sites.count);
        System.arraycopy(sites.p, 0, copy.p, 0, 2 * sites.count);
        System.arraycopy(sites.id, 0, copy.id, 0, sites.count);
        copy.count = sites.count;
        return copy;
    }

    /** The sites in order, as "id@x,y" strings, for comparing two orders. */
    private static List<String> list(DivConq.Sites sites) {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < sites.count; i++) {
            list.add(sites.id[i] + "@" + sites.p[2 * i] + "," + sites.p[2 * i + 1]);
        }
        return list;
    }

    private static int[] ids(DivConq.Sites sites) {
        return Arrays.copyOf(sites.id, sites.count);
    }

    private static DivConq.Shuffler shuffler() {
        return new DivConq.Shuffler(1, null);
    }

    /** The Rust port's 64-bit linear congruential step. */
    private static long lcg(long s) {
        return s * 6364136223846793005L + 1442695040888963407L;
    }

    /** A deterministic scatter with many repeated coordinates, and so with many repeated points when n is large. */
    private static double[][] scatter(int n) {
        long s = 12345;
        double[][] points = new double[n][];
        for (int i = 0; i < n; i++) {
            s = lcg(s);
            double x = ((s >>> 33) % 17) * 0.5;
            double y = (double) ((s >>> 13) % 23) - 11.0;
            points[i] = new double[] {x, y};
        }
        return points;
    }

    /** Lexicographic order by x, then y, with negative zero equal to zero, as Rust's partial_cmp has it. */
    private static final Comparator<double[]> LEXICOGRAPHIC = (a, c) -> {
        if (a[0] < c[0]) {
            return -1;
        } else if (a[0] > c[0]) {
            return 1;
        } else if (a[1] < c[1]) {
            return -1;
        } else if (a[1] > c[1]) {
            return 1;
        }
        return 0;
    };

    /**
     * {@code n} points at different places, many of them sharing a coordinate: a shuffled part of a grid, with negative
     * zero for some of the zeros.
     */
    private static double[][] distinct(int n, long salt) {
        int side = 2 * (int) Math.ceil(Math.sqrt(n)) + 2;
        List<double[]> points = new ArrayList<>();
        for (int k = 0; k < side * side; k++) {
            double x = (double) (k % side) - 2.0;
            double y = (double) (k / side) * 0.25 - 1.0;
            points.add(new double[] {k % 3 == 0 ? -x : x, k % 5 == 0 ? -y : y});
        }
        // The sign changes fold the grid over, which makes repeats.
        points.sort(LEXICOGRAPHIC);
        List<double[]> deduped = new ArrayList<>();
        for (double[] p : points) {
            double[] last = deduped.isEmpty() ? null : deduped.get(deduped.size() - 1);
            if (last == null || !(last[0] == p[0] && last[1] == p[1])) {
                deduped.add(p);
            }
        }
        long s = salt * 0x9E3779B97F4A7C15L | 1;
        for (int i = deduped.size() - 1; i >= 1; i--) {
            s = lcg(s);
            int j = (int) ((s >>> 33) % (i + 1));
            double[] t = deduped.get(i);
            deduped.set(i, deduped.get(j));
            deduped.set(j, t);
        }
        assertThat(deduped.size()).isGreaterThanOrEqualTo(n);
        return deduped.subList(0, n).toArray(new double[0][]);
    }

    private static boolean lexLe(DivConq.Sites sites, int a, int c, int axis) {
        double a0 = sites.p[2 * a + axis];
        double a1 = sites.p[2 * a + 1 - axis];
        double c0 = sites.p[2 * c + axis];
        double c1 = sites.p[2 * c + 1 - axis];
        return a0 < c0 || (a0 == c0 && a1 <= c1);
    }

    private static void assertPermutation(DivConq.Sites original, DivConq.Sites shuffled) {
        int[] a = ids(original);
        int[] c = ids(shuffled);
        Arrays.sort(a);
        Arrays.sort(c);
        assertThat(c).isEqualTo(a);
    }

    /** The partitioning loop exactly as the original has it, for comparison with {@link DivConq.Keys#partition}. */
    private static long partitionPlain(DivConq.Keys sortarray, int axis, int left, int right) {
        while (left < right) {
            // Search for a vertex whose x-coordinate is too large for the left.
            do {
                left++;
            } while (left <= right && sortarray.before(axis, left));
            // Search for a vertex whose x-coordinate is too small for the right.
            do {
                right--;
            } while (left <= right && sortarray.after(axis, right));
            if (left < right) {
                // Swap the left and right vertices.
                sortarray.swap(left, right);
            }
        }
        return DivConq.pack(left, right);
    }

    /** The block-wise partition makes the original's swaps and ends where the original ends. */
    @Test
    void partitionIsTheOriginalPartition() {
        long[] s = {99};
        java.util.function.LongUnaryOperator next = bound -> {
            s[0] = lcg(s[0]);
            return (s[0] >>> 33) % bound;
        };
        List<Integer> sizes = new ArrayList<>();
        for (int n = 1; n <= 20; n++) {
            sizes.add(n);
        }
        for (int n : new int[] {31, 32, 33, 47, 62, 66, 90, 126, 63, 64, 65, 127, 128, 129, 130, 191, 192, 193, 255,
            256, 257, 300, 511, 512, 513, 1000, 2500}) {
            sizes.add(n);
        }
        for (int n : sizes) {
            // Few distinct values make many vertices equal to the pivot; many make nearly all of them differ from it.
            for (long spread : new long[] {1, 2, 3, 7, 40, 100_000}) {
                for (int round = 0; round < 6; round++) {
                    double[][] points = new double[n][];
                    for (int i = 0; i < n; i++) {
                        double x = next.applyAsLong(spread);
                        double y = next.applyAsLong(spread);
                        points[i] = new double[] {x, y};
                    }
                    if (round == 4) {
                        // Already in order.
                        Arrays.sort(points, LEXICOGRAPHIC);
                    } else if (round == 5) {
                        // In reverse order.
                        Arrays.sort(points, LEXICOGRAPHIC.reversed());
                    }
                    DivConq.Sites original = sitesOf(points);
                    int pivot = (int) next.applyAsLong(n);
                    for (int axis = 0; axis < 2; axis++) {
                        String what = "n " + n + ", spread " + spread + ", axis " + axis;
                        DivConq.Sites plain = copy(original);
                        DivConq.Sites blocks = copy(original);
                        plain.pivot(pivot);
                        blocks.pivot(pivot);
                        long expected = partitionPlain(plain, axis, -1, n);
                        long found = blocks.partition(axis, 0, n);
                        assertThat(found).as(what).isEqualTo(expected);
                        assertThat(list(blocks)).as(what).isEqualTo(list(plain));
                        if (n <= 128) {
                            // The end game alone, from the start.
                            DivConq.Sites ended = copy(original);
                            ended.pivot(pivot);
                            found = ended.partitionEnd(axis, 0, -1, n);
                            assertThat(found).as(what).isEqualTo(expected);
                            assertThat(list(ended)).as(what).isEqualTo(list(plain));
                        }
                    }
                    // The ranks make the same swaps as the coordinates they stand for.
                    if (spread == 100_000) {
                        DivConq.Sites sorted = copy(original);
                        sorted.sort(0, 0, n);
                        if (!DivConq.hasEqualNeighbors(sorted, 0, n)) {
                            DivConq.Ranks ranks = new DivConq.Ranked(sorted, false).unsorted;
                            DivConq.Sites plain = copy(original);
                            plain.pivot(pivot);
                            ranks.pivot(pivot);
                            long expected = partitionPlain(plain, 0, -1, n);
                            assertThat(ranks.partition(0, 0, n)).as("ranks, n %d", n).isEqualTo(expected);
                        }
                    }
                }
            }
        }
    }

    @Test
    void vertexsortOrdersLexicographically() {
        for (int n : new int[] {2, 3, 4, 5, 10, 57, 300}) {
            DivConq.Sites original = sitesOf(scatter(n));
            DivConq.Sites arr = copy(original);
            shuffler().vertexsort(arr, 0, arr.count);
            assertPermutation(original, arr);
            for (int i = 1; i < n; i++) {
                assertThat(lexLe(arr, i - 1, i, 0)).as("n = %d", n).isTrue();
            }
        }
    }

    @Test
    void vertexsortTwoVerticesUsesYAsTiebreak() {
        DivConq.Sites arr = sitesOf(new double[][] {{1.0, 2.0}, {1.0, -2.0}});
        shuffler().vertexsort(arr, 0, arr.count);
        assertThat(ids(arr)).containsExactly(1, 0);
    }

    @Test
    void vertexmedianPartitionsOnEachAxis() {
        for (int axis = 0; axis < 2; axis++) {
            for (int n : new int[] {2, 3, 4, 7, 20, 101}) {
                for (int median = 1; median < n; median++) {
                    DivConq.Sites original = sitesOf(scatter(n));
                    DivConq.Sites arr = copy(original);
                    shuffler().vertexmedian(arr, 0, n, median, axis);
                    assertPermutation(original, arr);
                    for (int lo = 0; lo < median; lo++) {
                        for (int hi = median; hi < n; hi++) {
                            assertThat(lexLe(arr, lo, hi, axis))
                                    .as("axis %d, n %d, median %d", axis, n, median)
                                    .isTrue();
                        }
                    }
                }
            }
        }
    }

    /** Checks the partition {@code alternateaxes()} promises at every level of the recursion. */
    private static void checkAlternating(DivConq.Sites arr, int from, int n, int axis) {
        int divider = n >> 1;
        if (n <= 3) {
            axis = 0;
        }
        for (int lo = from; lo < from + divider; lo++) {
            for (int hi = from + divider; hi < from + n; hi++) {
                assertThat(lexLe(arr, lo, hi, axis)).isTrue();
            }
        }
        if (n - divider >= 2) {
            if (divider >= 2) {
                checkAlternating(arr, from, divider, 1 - axis);
            }
            checkAlternating(arr, from + divider, n - divider, 1 - axis);
        }
    }

    @Test
    void alternateaxesPartitionsWithAlternatingCuts() {
        for (int axis = 0; axis < 2; axis++) {
            for (int n : new int[] {2, 3, 4, 5, 6, 13, 64, 250}) {
                DivConq.Sites original = sitesOf(scatter(n));
                DivConq.Sites arr = copy(original);
                shuffler().alternateaxes(arr, 0, n, axis);
                assertPermutation(original, arr);
                checkAlternating(arr, 0, n, axis);
            }
        }
    }

    private static int[] sizes(int from, int to, int... more) {
        int[] sizes = new int[to - from + 1 + more.length];
        for (int n = from; n <= to; n++) {
            sizes[n - from] = n;
        }
        System.arraycopy(more, 0, sizes, to - from + 1, more.length);
        return sizes;
    }

    /** The order that needs no random numbers is the original's order, whatever the cuts and the threads. */
    @Test
    void theFastOrderIsTheExactOrder() {
        int[][] runs = {{1, 8192}, {2, 4}, {5, 16}, {16, 4}};
        for (int n : sizes(2, 40, 63, 64, 65, 100, 257, 1000, 4097)) {
            for (boolean dwyer : new boolean[] {true, false}) {
                for (long salt = 0; salt < 3; salt++) {
                    DivConq.Sites original = sitesOf(distinct(n, salt));
                    DivConq.Arrangement exact = DivConq.arrangeExact(copy(original), dwyer, 1, null);
                    assertThat(exact).isNotNull();
                    assertThat(exact.duplicates().count).isZero();
                    for (int[] run : runs) {
                        DivConq.Sites fast = copy(original);
                        assertThat(DivConq.arrangeFast(fast, dwyer, run[0], run[1])).isTrue();
                        assertThat(list(fast))
                                .as("n %d, dwyer %s, threads %d", n, dwyer, run[0])
                                .isEqualTo(list(exact.sites()));
                    }
                }
            }
        }
    }

    /** Two vertices at one place are always noticed, wherever the cuts fall. */
    @Test
    void theFastOrderNoticesDuplicates() {
        for (int n : new int[] {2, 3, 4, 5, 8, 9, 31, 100, 513, 2000}) {
            for (boolean dwyer : new boolean[] {true, false}) {
                for (int salt = 0; salt < 40; salt++) {
                    double[][] points = distinct(n, salt);
                    // Repeat one point, at a place that varies.
                    int from = (salt * 7919) % n;
                    int to = (salt * 104_729 + 1) % n;
                    if (from == to) {
                        continue;
                    }
                    points[to] = points[from].clone();
                    if (salt % 2 == 1) {
                        // Equal, though not the same bits.
                        points[to] = new double[] {points[to][0] + 0.0, -points[to][1] * -1.0};
                        if (points[to][0] == 0.0) {
                            points[to][0] = -points[from][0];
                        }
                    }
                    DivConq.Sites fast = sitesOf(points);
                    assertThat(DivConq.arrangeFast(fast, dwyer, 3, 4)).as("n %d, salt %d", n, salt).isFalse();
                    DivConq.Arrangement exact = DivConq.arrangeExact(sitesOf(points), dwyer, 1, null);
                    assertThat(exact).isNotNull();
                    assertThat(exact.duplicates().count).isEqualTo(1);
                    assertThat(exact.sites().count).isEqualTo(n - 1);
                }
            }
        }
    }

    /** A sort that is told to stop says so instead of giving an order. */
    @Test
    void aCancelledSortGivesNothing() {
        DivConq.Cancel cancel = new DivConq.Cancel();
        cancel.set = true;
        DivConq.Sites sites = sitesOf(distinct(5000, 1));
        assertThat(DivConq.arrangeExact(copy(sites), true, 1, cancel)).isNull();
        assertThat(ranked(sites, true).replay(1, cancel)).isEqualTo(-1);
        cancel.set = false;
        assertThat(DivConq.arrangeExact(copy(sites), true, 1, cancel)).isNotNull();
        assertThat(ranked(sites, true).replay(1, cancel)).isNotEqualTo(-1);
    }

    /** A sort whose owner is gone stops as if it had been told to. */
    @Test
    void aSortForNobodyStops() {
        DivConq.Cancel cancel = new DivConq.Cancel();
        cancel.owner = new java.lang.ref.WeakReference<>(null);
        DivConq.Sites sites = sitesOf(distinct(5000, 1));
        assertThat(ranked(sites, true).replay(1, cancel)).isEqualTo(-1);
    }

    private static DivConq.Ranked ranked(DivConq.Sites sites, boolean dwyer) {
        DivConq.Sites sorted = copy(sites);
        DivConq.sortSites(sorted, 0, sorted.count, 0, new DivConq.Budget(3), 16);
        for (int i = 1; i < sorted.count; i++) {
            assertThat(sorted.less(0, i - 1, i)).isTrue();
        }
        return new DivConq.Ranked(sorted, dwyer);
    }

    /**
     * Going through the original's sort with ranks in place of coordinates draws as many random numbers as the sort
     * itself, whatever state the generator starts in.
     */
    @Test
    void theReplayByRankLeavesTheExactSeed() {
        for (int n : sizes(2, 40, 63, 64, 65, 100, 129, 257, 1000, 4097, 20_000)) {
            for (boolean dwyer : new boolean[] {true, false}) {
                for (long salt = 0; salt < 3; salt++) {
                    DivConq.Sites original = sitesOf(distinct(n, salt));
                    long seed = 1 + salt * 271_828;
                    DivConq.Arrangement exact = DivConq.arrangeExact(copy(original), dwyer, seed, null);
                    assertThat(exact).isNotNull();
                    assertThat(exact.duplicates().count).isZero();
                    long replayed = ranked(original, dwyer).replay(seed, null);
                    assertThat(replayed).as("n %d, dwyer %s, salt %d", n, dwyer, salt).isEqualTo(exact.seed());
                }
            }
        }
    }

    /**
     * Going through the original's sort with ranks on this thread gives the original's order too, not just its seed.
     */
    @Test
    void arrangingByRankGivesTheExactOrderAndSeed() {
        for (int n : sizes(1, 40, 63, 64, 65, 100, 129, 257, 1000, 4097, 20_000)) {
            for (boolean dwyer : new boolean[] {true, false}) {
                for (long salt = 0; salt < 3; salt++) {
                    DivConq.Sites original = sitesOf(distinct(n, salt));
                    long seed = 1 + salt * 271_828;
                    DivConq.Arrangement exact = DivConq.arrangeExact(copy(original), dwyer, seed, null);
                    assertThat(exact).isNotNull();
                    DivConq.Sites sorted = copy(original);
                    sorted.sort(0, 0, sorted.count);
                    DivConq.Arrangement arranged = new DivConq.Ranked(sorted, dwyer).arrange(sorted, seed);
                    String what = "n " + n + ", dwyer " + dwyer + ", salt " + salt;
                    assertThat(ids(arranged.sites())).as(what).isEqualTo(ids(exact.sites()));
                    assertThat(arranged.seed()).as(what).isEqualTo(exact.seed());
                }
            }
        }
    }

    /** The seed found on another thread is the one the original's sort leaves, as is the one found when wanted. */
    @Test
    void aPendingSeedResolvesToTheExactSeed() {
        for (boolean dwyer : new boolean[] {true, false}) {
            double[][] points = distinct(3000, 2);
            Mesh m = meshWith(points);
            long seed = 4242;
            DivConq.Arrangement exact = DivConq.arrangeExact(sitesOf(points), dwyer, seed, null);
            assertThat(exact).isNotNull();
            assertThat(new DivConq.Idle(dwyer, seed).resolve(m)).isEqualTo(exact.seed());
            DivConq.Replay replay = DivConq.Replay.start(ranked(sitesOf(points), dwyer), seed);
            assertThat(replay).isNotNull();
            // An interrupt neither cuts the wait short nor is lost.
            Thread.currentThread().interrupt();
            assertThat(new DivConq.Running(replay, dwyer, seed).resolve(m)).isEqualTo(exact.seed());
            assertThat(Thread.interrupted()).isTrue();
            // A replay that was cancelled leaves the work to the thread that wants the seed.
            DivConq.Replay cancelled = DivConq.Replay.start(ranked(sitesOf(points), dwyer), seed);
            assertThat(cancelled).isNotNull();
            cancelled.cancel();
            assertThat(new DivConq.Running(cancelled, dwyer, seed).resolve(m)).isEqualTo(exact.seed());
        }
    }

    /** A seed that will not be wanted stops being worked out, and the work has stopped when the mesh says so. */
    @Test
    void aDiscardedSeedStopsItsReplay() {
        double[][] points = distinct(1_000_000, 3);
        Mesh m = meshWith(new double[][] {{0, 0}, {1, 0}});
        DivConq.Replay replay = DivConq.Replay.start(ranked(sitesOf(points), true), 4242);
        assertThat(replay).isNotNull();
        m.deferseed(new DivConq.Running(replay, true, 4242));
        m.discardseed();
        assertThat(Thread.getAllStackTraces().keySet()).noneMatch(t -> t.getName().equals("triangle-seed-replay"));
        assertThat(replay.finish()).as("the seed of a cancelled replay").isEqualTo(-1);
    }
    @Test
    void joinAndInPiecesRunEverythingOnce() {
        for (int threads : new int[] {4, 1}) {
            for (boolean fork : new boolean[] {false, true}) {
                int[] results = new int[2];
                DivConq.join(new DivConq.Budget(threads), fork, () -> results[0] = 1, () -> results[1] = 2);
                assertThat(results).containsExactly(1, 2);
            }
        }
        // Every thread the budget lends comes back.
        DivConq.Budget budget = new DivConq.Budget(3);
        assertThat(spread(budget, 7)).isEqualTo(128);
        assertThat(budget.free.get()).isEqualTo(2);
        for (int threads : new int[] {1, 2, 3, 7, 64}) {
            for (int len : new int[] {0, 1, 2, 5, 100, 1001}) {
                int[] items = new int[len];
                DivConq.inPieces(0, len, threads, (from, to) -> {
                    for (int i = from; i < to; i++) {
                        items[i]++;
                    }
                });
                assertThat(Arrays.stream(items).allMatch(item -> item == 1))
                        .as("threads %d, len %d", threads, len)
                        .isTrue();
            }
        }
    }

    private static int spread(DivConq.Budget budget, int depth) {
        if (depth == 0) {
            return 1;
        }
        int[] halves = new int[2];
        DivConq.join(
                budget, true, () -> halves[0] = spread(budget, depth - 1), () -> halves[1] = spread(budget, depth - 1));
        return halves[0] + halves[1];
    }

    @Test
    void eachRunsEveryItemOnce() {
        for (int threads : new int[] {1, 2, 7}) {
            AtomicInteger[] items = new AtomicInteger[50];
            for (int i = 0; i < items.length; i++) {
                items[i] = new AtomicInteger();
            }
            DivConq.each(items, threads, AtomicInteger::incrementAndGet);
            for (AtomicInteger item : items) {
                assertThat(item.get()).as("threads %d", threads).isEqualTo(1);
            }
        }
    }

    @Test
    void aFailureOnAnotherThreadIsRethrown() {
        DivConq.Budget budget = new DivConq.Budget(2);
        IllegalStateException failure = new IllegalStateException("left");
        Throwable thrown = null;
        try {
            DivConq.join(budget, true, () -> {
                throw failure;
            }, () -> {});
        } catch (IllegalStateException e) {
            thrown = e;
        }
        assertThat(thrown).isSameAs(failure);
        assertThat(budget.free.get()).isEqualTo(1);
    }

    @Test
    void twoVerticesFormAnEdgeWithTwoHullEdges() {
        Behavior b = Behavior.parse("Q");
        Mesh m = meshWith(new double[][] {{3.0, 1.0}, {0.0, 0.0}});
        m.eextras = 0;
        m.initializetrisubpools(b);
        int hulledges = DivConq.divconqdelaunay(m, b, false);
        // Two bounding triangles, one per side of the edge, both removed.
        assertThat(hulledges).isEqualTo(2);
        assertThat(m.triangles.items).isZero();
        assertThat(m.triangles.maxitems()).isEqualTo(2);
        // The second ghost's neighbor across the edge was already dissolved, so only the leftmost vertex is marked
        // (as in C).
        assertThat(m.vertexmark(1)).isEqualTo(1);
        assertThat(m.vertexmark(0)).isZero();
        assertThat(DivConq.delaunay(m, b, true)).isZero();
    }
}
