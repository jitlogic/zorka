package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.MetricsRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixTraceOutput;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@link ZabbixTraceOutput#submit} runs on the caller's thread and must not swallow the caller's interrupt. */
public class ZabbixTraceOutputSubmitUnitTest {

    @After
    public void clearInterrupt() {
        Thread.interrupted();
    }

    /** Never started (the constructor does not connect), so submitted records stay in the queue. */
    private static ZabbixTraceOutput output(int qlen) throws Exception {
        return new ZabbixTraceOutput(new SymbolRegistry(), new MetricsRegistry(),
                "127.0.0.1", 1, "test", qlen, 65536, 1, 10, 2, 1000, 0);
    }

    private static long dropped() {
        return AgentDiagnostics.get(AgentDiagnostics.ZICO_PACKETS_DROPPED);
    }

    @Test
    public void interruptedCallerKeepsFlagAndRecordIsQueued() throws Exception {
        ZabbixTraceOutput out = output(4);
        long before = dropped();

        Thread.currentThread().interrupt();
        boolean submitted = out.submit(new TraceRecord());
        boolean flag = Thread.interrupted();

        assertTrue("record dropped only because the caller was interrupted", submitted);
        assertEquals(1, out.getSubmitQueue().size());
        assertTrue("interrupt flag of the caller was lost", flag);
        assertEquals("no drop expected", before, dropped());
    }

    @Test
    public void interruptedCallerKeepsFlagWhenQueueFullAndCountsDropOnce() throws Exception {
        ZabbixTraceOutput out = output(1);
        assertTrue(out.submit(new TraceRecord()));
        long before = dropped();

        Thread.currentThread().interrupt();
        boolean submitted = out.submit(new TraceRecord());
        boolean flag = Thread.interrupted();

        assertFalse(submitted);
        assertEquals(1, out.getSubmitQueue().size());
        assertTrue("interrupt flag of the caller was lost", flag);
        assertEquals("drop must be counted exactly once", before + 1, dropped());
    }

    @Test
    public void notInterruptedCallerIsUnchanged() throws Exception {
        ZabbixTraceOutput out = output(4);
        long before = dropped();

        boolean submitted = out.submit(new TraceRecord());

        assertTrue(submitted);
        assertEquals(1, out.getSubmitQueue().size());
        assertFalse(Thread.currentThread().isInterrupted());
        assertEquals(before, dropped());
    }

    /** A virtual thread may miss the wake-up after a timed wait (JDK-8369227), so it gets none. */
    @Test(timeout = 60000)
    public void virtualThreadDoesNotWaitForAFullQueueAndCountsEachDrop() throws Exception {
        Method startVirtual = null;
        try {
            startVirtual = Thread.class.getMethod("startVirtualThread", Runnable.class);
        } catch (NoSuchMethodException e) {
            Assume.assumeNoException("no virtual threads before JDK 21", e);
        }
        ZabbixTraceOutput out = output(1);
        assertTrue(out.submit(new TraceRecord()));
        long before = dropped();
        AtomicInteger refused = new AtomicInteger();
        AtomicLong nanos = new AtomicLong();

        Runnable task = () -> {
            long t0 = System.nanoTime();
            for (int i = 0; i < 2000; i++) {
                if (!out.submit(new TraceRecord())) {
                    refused.incrementAndGet();
                }
            }
            nanos.set(System.nanoTime() - t0);
        };
        ((Thread) startVirtual.invoke(null, task)).join();

        assertEquals(2000, refused.get());
        assertEquals(before + 2000, dropped());
        long ms = TimeUnit.NANOSECONDS.toMillis(nanos.get());
        assertTrue(ms + " ms: 1 ms for each would be 2000", ms < 2000);
    }

    /** With no queue every finished trace would throw a NullPointerException on the application thread. */
    private static void assertRejected(int qlen) throws Exception {
        try {
            output(qlen);
            fail("qlen=" + qlen + " must be rejected");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("tracer.net.qlen"));
        }
    }

    @Test
    public void zeroQueueLengthIsRejected() throws Exception {
        assertRejected(0);
    }

    @Test
    public void negativeQueueLengthIsRejected() throws Exception {
        assertRejected(-1);
    }
}
