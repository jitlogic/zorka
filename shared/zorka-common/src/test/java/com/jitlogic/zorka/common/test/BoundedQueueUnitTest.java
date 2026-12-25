package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.BoundedQueue;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@link BoundedQueue} never holds more than its capacity, keeps the order, and loses neither items nor slots. */
public class BoundedQueueUnitTest {

    private static BoundedQueue<String> queue(int capacity, String... items) {
        BoundedQueue<String> q = new BoundedQueue<String>(capacity);
        for (String item : items) {
            assertTrue(q.offer(item));
        }
        return q;
    }

    /** All slots are free again: the queue takes exactly {@code capacity} items. */
    private static void assertAllSlotsFree(BoundedQueue<String> q, int capacity) {
        assertEquals(0, q.size());
        assertEquals(capacity, q.remainingCapacity());
        for (int i = 0; i < capacity; i++) {
            assertTrue("slot " + i + " lost", q.offer("x"));
        }
        assertFalse("more slots than the capacity", q.offer("x"));
    }

    @Test
    public void refusesWhatExceedsTheCapacityAndKeepsTheOrder() throws Exception {
        BoundedQueue<String> q = queue(2, "a", "b");

        assertFalse(q.offer("c"));
        assertFalse(q.offer("c", 1, TimeUnit.MILLISECONDS));

        assertEquals(2, q.size());
        assertEquals("[a, b]", q.toString());
        assertEquals("a", q.peek());
        assertEquals("a", q.take());
        assertEquals("b", q.poll());
        assertNull(q.poll());
        assertNull(q.poll(1, TimeUnit.MILLISECONDS));
        assertAllSlotsFree(q, 2);
    }

    @Test
    public void drainToFreesOneSlotPerItem() {
        BoundedQueue<String> q = queue(4, "a", "b", "c", "d");
        List<String> target = new ArrayList<String>();

        assertEquals(3, q.drainTo(target, 3));
        assertEquals(1, q.size());
        assertEquals(1, q.drainTo(target));
        assertEquals(0, q.drainTo(target));

        assertEquals(Arrays.asList("a", "b", "c", "d"), target);
        assertAllSlotsFree(q, 4);
    }

    @Test
    public void clearFreesAllSlots() {
        BoundedQueue<String> q = queue(3, "a", "b", "c");

        q.clear();

        assertAllSlotsFree(q, 3);
    }

    @Test
    public void aRefusedNullTakesNoSlot() {
        BoundedQueue<String> q = queue(2);
        try {
            q.offer(null);
            fail("null accepted");
        } catch (NullPointerException expected) {
        }
        assertAllSlotsFree(q, 2);
    }

    @Test(timeout = 10000)
    public void putAndTimedOfferWaitForASlot() throws Exception {
        final BoundedQueue<String> q = queue(1, "a");
        Thread taker = new Thread(() -> {
            try {
                for (int i = 0; i < 2; i++) {
                    Thread.sleep(50);
                    q.take();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        taker.start();

        q.put("b");
        assertTrue(q.offer("c", 5, TimeUnit.SECONDS));

        taker.join();
        assertEquals("[c]", q.toString());
    }

    @Test(timeout = 60000)
    public void concurrentProducersNeitherExceedTheCapacityNorLoseItems() throws Exception {
        final int producers = 4, count = 50000, capacity = 8;
        final BoundedQueue<int[]> q = new BoundedQueue<int[]>(capacity);
        int held = 0;
        Thread[] threads = new Thread[producers];
        for (int p = 0; p < producers; p++) {
            final int id = p;
            threads[p] = new Thread(() -> {
                for (int i = 0; i < count; i++) {
                    while (!q.offer(new int[]{id, i})) {
                        Thread.yield();
                    }
                }
            });
            threads[p].start();
        }

        int[] next = new int[producers];
        List<int[]> batch = new ArrayList<int[]>();
        for (int got = 0; got < producers * count; got += batch.size()) {
            batch.clear();
            // Only this thread takes items: no slot is freed during the count.
            int seen = 0;
            for (int[] ignored : q) {
                seen++;
            }
            held = Math.max(held, Math.max(seen, q.size()));
            batch.add(q.take());
            q.drainTo(batch, 3);
            for (int[] item : batch) {
                assertEquals("order of producer " + item[0], next[item[0]]++, item[1]);
            }
        }
        for (Thread t : threads) {
            t.join();
        }

        assertTrue("held " + held, held <= capacity);
        assertEquals(0, q.size());
        assertEquals(capacity, q.remainingCapacity());
    }
}
