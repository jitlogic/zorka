package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.MetricsRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixTraceOutput;
import org.junit.After;
import org.junit.Test;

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
