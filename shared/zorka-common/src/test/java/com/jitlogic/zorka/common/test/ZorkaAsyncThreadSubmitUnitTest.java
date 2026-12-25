package com.jitlogic.zorka.common.test;

import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** {@link ZorkaAsyncThread#submit} runs on the caller's thread and must not swallow the caller's interrupt. */
public class ZorkaAsyncThreadSubmitUnitTest {

    /** Never started, so submitted items stay in the queue. */
    private static final class Out extends ZorkaAsyncThread<String> {
        Out(int qlen) {
            super("submit-test", qlen, 1);
        }

        @Override
        protected void process(List<String> items) {
        }
    }

    @After
    public void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    public void interruptedCallerKeepsFlagAndRecordIsQueued() {
        Out out = new Out(4);

        Thread.currentThread().interrupt();
        boolean submitted = out.submit("a");
        boolean flag = Thread.interrupted();

        assertTrue("record dropped only because the caller was interrupted", submitted);
        assertEquals("[a]", out.getSubmitQueue().toString());
        assertTrue("interrupt flag of the caller was lost", flag);
    }

    @Test
    public void interruptedCallerKeepsFlagWhenQueueFull() {
        Out out = new Out(1);
        assertTrue(out.submit("a"));

        Thread.currentThread().interrupt();
        boolean submitted = out.submit("b");
        boolean flag = Thread.interrupted();

        assertFalse(submitted);
        assertEquals("[a]", out.getSubmitQueue().toString());
        assertTrue("interrupt flag of the caller was lost", flag);
    }

    @Test
    public void notInterruptedCallerIsUnchanged() {
        Out out = new Out(4);

        boolean submitted = out.submit("a");

        assertTrue(submitted);
        assertEquals("[a]", out.getSubmitQueue().toString());
        assertFalse(Thread.currentThread().isInterrupted());
    }

    /** Submits {@code n} items to a full queue on a virtual thread, or on a platform thread without {@code startVirtual}. @return duration in ms */
    private static long submitToFullQueue(int n, Method startVirtual) throws Exception {
        Out out = new Out(1);
        assertTrue(out.submit("a"));
        AtomicInteger refused = new AtomicInteger();
        AtomicLong nanos = new AtomicLong();
        Runnable task = () -> {
            long t0 = System.nanoTime();
            for (int i = 0; i < n; i++) {
                if (!out.submit("b")) {
                    refused.incrementAndGet();
                }
            }
            nanos.set(System.nanoTime() - t0);
        };
        Thread thread;
        if (startVirtual != null) {
            thread = (Thread) startVirtual.invoke(null, task);
        } else {
            thread = new Thread(task);
            thread.start();
        }
        thread.join();

        assertEquals(n, refused.get());
        assertEquals("[a]", out.getSubmitQueue().toString());
        return TimeUnit.NANOSECONDS.toMillis(nanos.get());
    }

    /** A virtual thread may miss the wake-up after a timed wait (JDK-8369227), so it gets none. */
    @Test(timeout = 60000)
    public void virtualThreadDoesNotWaitForAFullQueue() throws Exception {
        Method startVirtual = null;
        try {
            startVirtual = Thread.class.getMethod("startVirtualThread", Runnable.class);
        } catch (NoSuchMethodException e) {
            Assume.assumeNoException("no virtual threads before JDK 21", e);
        }

        long ms = submitToFullQueue(2000, startVirtual);

        assertTrue(ms + " ms: 1 ms for each would be 2000", ms < 2000);
    }

    @Test(timeout = 60000)
    public void platformThreadWaitsAMillisecondForAFullQueue() throws Exception {
        long ms = submitToFullQueue(20, null);

        assertTrue(ms + " ms", ms >= 20);
    }
}
