package com.example.placeholder.triangle.impl.java;

/**
 * A FIFO queue of {@code int}s over a growable {@code int[]}, for the mesher's breadth-first floods and its
 * encroachment work queue. The live elements are {@code a[head, tail)}; when the array fills, it compacts them to the
 * front if that frees at least half of it, and doubles it otherwise.
 */
final class IntQueue {

    private int[] a = new int[16];
    private int head;
    private int tail;

    boolean isEmpty() {
        return head == tail;
    }

    void enqueue(int v) {
        if (tail == a.length) {
            int n = tail - head;
            if (2 * n <= a.length) {
                System.arraycopy(a, head, a, 0, n);
            } else {
                int[] grown = new int[2 * a.length];
                System.arraycopy(a, head, grown, 0, n);
                a = grown;
            }
            head = 0;
            tail = n;
        }
        a[tail++] = v;
    }

    int dequeue() {
        int v = a[head++];
        if (head == tail) {
            head = 0;
            tail = 0;
        }
        return v;
    }
}
