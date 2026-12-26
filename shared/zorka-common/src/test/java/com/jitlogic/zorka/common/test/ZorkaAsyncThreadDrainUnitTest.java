package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import org.junit.After;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@link ZorkaAsyncThread#drain} waits for what was queued before it, and for no longer than it is told. */
public class ZorkaAsyncThreadDrainUnitTest {

    /**
     * Takes {@code millis} for each item; {@code bad} throws an exception, {@code error} an {@code Error},
     * {@code block} waits until the test ends.
     */
    private static class Out extends ZorkaAsyncThread<String> {
        final List<String> processed = new CopyOnWriteArrayList<String>();
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final long millis;
        volatile int flushed;

        Out(long millis, int plen, int interval) {
            super("drain-test", 16, plen, interval);
            this.millis = millis;
        }

        @Override
        protected void process(List<String> items) {
            entered.countDown();
            try {
                Thread.sleep(millis);
                if (items.contains("block")) {
                    release.await();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (items.contains("bad")) {
                throw new IllegalStateException("bad item");
            }
            if (items.contains("error")) {
                throw new NoClassDefFoundError("bad item");
            }
            processed.addAll(items);
        }

        @Override
        protected void flush() {
            flushed = processed.size();
        }
    }

    private Out out;

    private Out start(Out o, String... items) {
        out = o;
        out.start();
        for (String item : items) {
            assertTrue(out.submit(item));
        }
        return out;
    }

    /** @return duration in ms */
    private long drain(long timeoutMs) {
        long start = System.nanoTime();
        out.drain(timeoutMs);
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @After
    public void stop() {
        if (out != null) {
            out.release.countDown();
            out.shutdown();
        }
    }

    @Test(timeout = 10000)
    public void waitsUntilAllItemsAreProcessedAndFlushed() {
        start(new Out(200, 2, 0), "a", "b", "c");

        long ms = drain(2000);

        assertEquals("each once, in order", Arrays.asList("a", "b", "c"), out.processed);
        assertEquals(3, out.flushed);
        assertTrue(ms + " ms", ms < 1900);
    }

    @Test(timeout = 10000)
    public void waitsForAnItemThatHasLeftTheQueue() throws Exception {
        start(new Out(300, 1, 0), "a");
        assertTrue(out.entered.await(5, TimeUnit.SECONDS));
        assertTrue(out.getSubmitQueue().isEmpty());

        drain(5000);

        assertEquals(1, out.flushed);
    }

    @Test(timeout = 10000)
    public void givesUpWhenTheTimeIsUp() {
        start(new Out(0, 1, 0), "block");

        long ms = drain(300);

        assertTrue(ms + " ms", ms >= 200 && ms <= 400);
        assertTrue(out.processed.isEmpty());
    }

    @Test(timeout = 10000)
    public void returnsAtOnceWithoutARunningThread() throws Exception {
        out = new Out(0, 1, 0);
        out.submit("a");
        assertTrue("never started", drain(5000) < 1000);

        out.start();
        assertTrue(out.entered.await(5, TimeUnit.SECONDS));
        out.shutdown();
        out.submit("b");
        assertTrue("stopped", drain(5000) < 1000);
    }

    @Test(timeout = 10000)
    public void returnsAtOnceWithoutAQueueOrItems() {
        ZorkaAsyncThread<String> direct = new ZorkaAsyncThread<String>("drain-test-direct", 0, 1) {
            @Override
            protected void process(List<String> items) {
            }
        };
        direct.start();
        direct.drain(5000);

        start(new Out(0, 1, 0));
        assertTrue(drain(5000) < 1000);
    }

    @Test(timeout = 10000)
    public void countsItemsOfferedToTheQueueItself() {
        start(new Out(100, 1, 0));
        assertTrue(out.getSubmitQueue().offer("a"));
        assertTrue(out.getSubmitQueue().offer("b"));

        drain(5000);

        assertEquals(2, out.flushed);
    }

    /** As the Zabbix output does to fill its packet. */
    @Test(timeout = 10000)
    public void countsItemsTakenWhileProcessing() {
        start(new Out(100, 1, 0) {
            @Override
            protected void process(List<String> items) {
                super.process(items);
                while (!submitQueue.isEmpty()) {
                    try {
                        processed.add(submitQueue.take());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }, "a", "b", "c");

        assertTrue(drain(5000) < 3000);

        assertEquals(Arrays.asList("a", "b", "c"), out.processed);
    }

    @Test(timeout = 10000)
    public void doesNotWaitForTheIntervalBetweenCycles() throws Exception {
        start(new Out(0, 1, 60), "a");
        for (int i = 0; i < 500 && out.flushed == 0; i++) {
            Thread.sleep(10);
        }
        out.submit("b");
        out.submit("c");
        Thread.sleep(100);
        assertEquals("the thread pauses", 1, out.processed.size());

        assertTrue(drain(5000) < 3000);

        assertEquals(Arrays.asList("a", "b", "c"), out.processed);
    }

    @Test(timeout = 10000)
    public void anItemThatFailsIsDoneToo() {
        start(new Out(0, 2, 0), "a", "bad", "b");

        assertTrue(drain(5000) < 3000);

        assertEquals(Arrays.asList("a", "b"), out.processed);
    }

    @Test(timeout = 10000)
    public void afterAnErrorInABatchTheOtherItemsAreDone() {
        out = new Out(0, 4, 0);
        for (String item : new String[]{"a", "error", "b", "c"}) {
            assertTrue(out.submit(item));
        }
        out.start();

        assertTrue(drain(5000) < 3000);

        assertEquals(Arrays.asList("a", "b", "c"), out.processed);
        assertEquals(3, out.flushed);
    }

    /** A steady stream of items does not hold it: it ends with those that were there. */
    @Test(timeout = 20000)
    public void doesNotWaitForItemsSubmittedLater() throws Exception {
        start(new Out(20, 1, 0), "a", "b");
        CountDownLatch end = new CountDownLatch(1);
        Thread submitter = new Thread(() -> {
            while (end.getCount() > 0) {
                out.submit("later");
            }
        });
        submitter.start();
        try {
            assertTrue(drain(8000) < 5000);
            assertEquals(Arrays.asList("a", "b"), out.processed.subList(0, 2));
        } finally {
            end.countDown();
            submitter.join();
        }
    }

    @Test(timeout = 10000)
    public void anInterruptEndsItAndIsKept() {
        start(new Out(0, 1, 0), "block");
        Thread.currentThread().interrupt();

        long ms = drain(5000);

        assertTrue("interrupt flag", Thread.interrupted());
        assertTrue(ms + " ms", ms < 1000);
        assertFalse(out.processed.contains("block"));
    }
}
