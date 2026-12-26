package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import org.junit.After;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** A {@link ZorkaAsyncThread} that may have to wait before it can process anything keeps its items in the queue. */
public class ZorkaAsyncThreadWaitUnitTest {

    /** Processes only while it is switched on; {@code block} waits until it is released, {@code error} throws. */
    private static class Out extends ZorkaAsyncThread<String> {
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        final List<String> processed = new ArrayList<String>();
        final AtomicInteger count = new AtomicInteger();
        final long millis;
        volatile int flushed;
        volatile Thread worker;
        private volatile boolean on;

        Out(int qlen, boolean on, long millis) {
            super("wait-test", qlen, 1, true);
            this.on = on;
            this.millis = millis;
        }

        void turn(boolean on) {
            this.on = on;
            wakeUp();
        }

        @Override
        protected boolean canTake() {
            return on;
        }

        @Override
        protected void init() {
            worker = Thread.currentThread();
        }

        @Override
        protected void process(List<String> items) {
            try {
                if (items.contains("block")) {
                    entered.countDown();
                    release.await();
                }
                if (items.contains("error")) {
                    throw new AssertionError("error in process");
                }
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            synchronized (processed) {
                processed.addAll(items);
            }
            count.addAndGet(items.size());
        }

        @Override
        protected void flush() {
            flushed = count.get();
        }

        List<String> processed() {
            synchronized (processed) {
                return new ArrayList<String>(processed);
            }
        }

        void awaitProcessed(int n) {
            while (count.get() < n) {
                Thread.yield();
            }
        }

        void awaitWaiting() {
            while (worker == null || worker.getState() != Thread.State.WAITING) {
                Thread.yield();
            }
        }
    }

    private Out out;

    private ZorkaTrapper savedTrapper;

    private Out start(int qlen, boolean on, long millis) {
        out = new Out(qlen, on, millis);
        out.start();
        return out;
    }

    @After
    public void tearDown() {
        if (out != null) {
            out.release.countDown();
            out.shutdown();
        }
        if (savedTrapper != null) {
            ZorkaLoggerFactory.getInstance().swapTrapper(savedTrapper);
        }
    }

    private static long millisSince(long nanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - nanos);
    }

    /** The thread waits on an empty queue when it is switched off: the next item must not slip through. */
    @Test(timeout = 60000)
    public void theFirstItemAfterItWasSwitchedOffStaysQueued() throws Exception {
        start(16, true, 0);
        for (int i = 0; i < 100; i++) {
            assertTrue(out.submit("on"));
            out.awaitProcessed(2 * i + 1);
            out.awaitWaiting();

            out.turn(false);
            assertTrue(out.submit("off"));
            Thread.sleep(5);
            assertEquals("round " + i, "[off]", out.getSubmitQueue().toString());

            out.turn(true);
            out.awaitProcessed(2 * i + 2);
        }
    }

    @Test(timeout = 60000)
    public void noWakeUpIsLostWhileItIsSwitchedOnAndOff() throws Exception {
        int n = 10000;
        start(n, false, 0);
        List<String> items = new ArrayList<String>();
        for (int i = 0; i < n; i++) {
            items.add("item" + i);
        }
        AtomicInteger refused = new AtomicInteger();
        Thread submitter = new Thread(() -> {
            for (String item : items) {
                if (!out.submit(item)) {
                    refused.incrementAndGet();
                }
            }
        });
        submitter.start();
        boolean on = false;
        while (submitter.isAlive()) {
            on = !on;
            out.turn(on);
        }
        out.turn(true);

        out.awaitProcessed(n);
        assertEquals(0, refused.get());
        assertEquals(items, out.processed());
    }

    @Test(timeout = 60000)
    public void eachItemWakesUpAWaitingThread() {
        start(16, true, 0);
        for (int i = 1; i <= 10000; i++) {
            assertTrue(out.submit("a"));
            out.awaitProcessed(i);
        }
    }

    @Test(timeout = 60000)
    public void aFullQueueRefusesAtOnceWhileItIsSwitchedOff() {
        start(1, false, 0);
        assertTrue(out.submit("a"));

        long start = System.nanoTime();
        for (int i = 0; i < 2000; i++) {
            assertFalse(out.submit("b"));
        }

        long ms = millisSince(start);
        assertTrue(ms + " ms: 1 ms for each would be 2000", ms < 2000);
        assertEquals("[a]", out.getSubmitQueue().toString());
    }

    @Test(timeout = 60000)
    public void aFullQueueIsWaitedForWhileItIsSwitchedOn() throws Exception {
        start(1, true, 0);
        assertTrue(out.submit("block"));
        assertTrue(out.entered.await(10, TimeUnit.SECONDS));
        assertTrue(out.submit("a"));

        long start = System.nanoTime();
        for (int i = 0; i < 20; i++) {
            assertFalse(out.submit("b"));
        }

        long ms = millisSince(start);
        assertTrue(ms + " ms", ms >= 20);
    }

    @Test(timeout = 60000)
    public void drainDoesNotWaitForItemsThatHaveToWait() {
        start(16, false, 0);
        out.submit("a");
        out.submit("b");

        long start = System.nanoTime();
        out.drain(2000);

        long ms = millisSince(start);
        assertTrue(ms + " ms", ms < 200);
        assertEquals("[a, b]", out.getSubmitQueue().toString());
    }

    @Test(timeout = 60000)
    public void drainEndsWhenItIsSwitchedOffMeanwhile() throws Exception {
        for (int i = 0; i < 100; i++) {
            Out o = start(16, true, 0);
            o.submit("block");
            o.submit("a");
            assertTrue(o.entered.await(10, TimeUnit.SECONDS));
            Thread drain = new Thread(() -> o.drain(2000));
            drain.start();
            while (drain.getState() != Thread.State.TIMED_WAITING) {
                Thread.yield();
            }

            long start = System.nanoTime();
            o.turn(false);
            drain.join();

            long ms = millisSince(start);
            assertTrue("round " + i + ": " + ms + " ms", ms < 200);
            assertEquals(0, o.count.get());
            o.release.countDown();
            o.shutdown();
        }
    }

    @Test(timeout = 60000)
    public void drainWaitsForAllItemsWhileItIsSwitchedOn() {
        start(16, true, 100);
        for (String item : Arrays.asList("a", "b", "c")) {
            out.submit(item);
        }

        long start = System.nanoTime();
        out.drain(2000);

        long ms = millisSince(start);
        assertEquals(3, out.flushed);
        assertEquals(Arrays.asList("a", "b", "c"), out.processed());
        assertTrue(ms + " ms", ms < 1900);
    }

    @Test(timeout = 60000)
    public void anErrorLosesOnlyItsItemAndTheNextOneWaitsAsBefore() throws Exception {
        start(16, true, 0);
        out.submit("error");
        out.submit("a");
        out.awaitProcessed(1);
        Thread worker = out.worker;
        out.awaitWaiting();

        out.turn(false);
        out.submit("b");
        Thread.sleep(5);
        assertEquals("[b]", out.getSubmitQueue().toString());
        out.turn(true);

        out.awaitProcessed(2);
        assertEquals(Arrays.asList("a", "b"), out.processed());
        assertSame("the same thread", worker, out.worker);
        assertTrue(worker.isAlive());
    }

    private void stopsWhileWaiting(boolean withItem) throws Exception {
        MemoryTrapper log = new MemoryTrapper();
        savedTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(log);
        for (int i = 0; i < 100; i++) {
            start(16, false, 0);
            if (withItem) {
                assertTrue(out.submit("a"));
            }
            if (i % 2 == 0) {   // else it is stopped on its way there
                out.awaitWaiting();
            }
            while (out.worker == null) {
                Thread.yield();
            }

            out.stop();

            out.worker.join(1000);
            assertFalse("round " + i + ": alive 1 s after stop()", out.worker.isAlive());
            assertEquals(0, out.count.get());
        }
        for (MemoryTrapper.TrapperMessage m : log.getAll()) {
            assertFalse(m.getMsg(), m.getLogLevel() == ZorkaLogLevel.ERROR
                    && m.getTag().contains(ZorkaAsyncThreadWaitUnitTest.class.getSimpleName()));
        }
    }

    @Test(timeout = 120000)
    public void stopEndsAThreadThatWaitsWithAnItemQueued() throws Exception {
        stopsWhileWaiting(true);
    }

    @Test(timeout = 120000)
    public void stopEndsAThreadThatWaitsOnAnEmptyQueue() throws Exception {
        stopsWhileWaiting(false);
    }
}
