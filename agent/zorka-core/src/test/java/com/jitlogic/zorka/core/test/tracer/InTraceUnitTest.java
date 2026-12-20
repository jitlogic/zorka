package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** {@code ifInTrace()} and {@code inTrace()} with the local tracer. */
public class InTraceUnitTest extends ZorkaFixture {

    private LTraceHandler th;
    private Map<String, Object> rec;

    public InTraceUnitTest() {
        configProperties.setProperty("tracer", "yes");
    }

    @Before
    public void setUp() {
        th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        rec = new HashMap<String, Object>();
        rec.put("X", 1);
    }

    private Map<String, Object> run() {
        return tracer.ifInTrace().process(rec);
    }

    @Test
    public void untracedThreadStopsTheChain() {
        assertNull(run());
        assertFalse(tracer.inTrace());
    }

    @Test
    public void methodCallWithoutASpanStopsTheChain() {
        th.traceEnter(42, 42L);

        assertNull(run());
        assertFalse(tracer.inTrace());
    }

    @Test
    public void insideASpanTheRecordPassesOn() {
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 42L, 0);

        assertSame(rec, run());
        assertTrue(tracer.inTrace());
    }

    @Test
    public void passesInsideASpanOfAnotherTraceTypeAsWell() {
        th.traceEnter(42, 42L);
        th.traceBegin(sid("JMS"), 42L, 0);

        assertSame(rec, run());
    }

    @Test
    public void passesInANestedMethodOfASpan() {
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 42L, 0);
        th.traceEnter(43, 43L);

        assertSame(rec, run());
        assertTrue(tracer.inTrace());
    }

    @Test
    public void passesInsideAResumedHandOffChild() throws Exception {
        final Object key = new Object();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 42L, 0);
        tracer.handOffContext(key);

        final AtomicReference<Object> inside = new AtomicReference<Object>();
        final AtomicReference<Object> before = new AtomicReference<Object>();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                before.set(tracer.inTrace());
                LTraceHandler h = ((LTracer) agentInstance.getTracer()).getLtHandler();
                h.traceEnter(50, 50L);
                tracer.resumeContext(key, "worker");
                inside.set(tracer.inTrace() && tracer.ifInTrace().process(rec) == rec);
            }
        });
        t.start();
        t.join(10000);

        assertEquals(false, before.get());
        assertEquals(true, inside.get());
    }

    @Test
    public void anotherThreadsAsyncSpanDoesNotCount() throws Exception {
        final Object key = new Object();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                tracer.asyncSpanBegin("async", key);
            }
        });
        t.start();
        t.join(10000);

        assertNull(run());
        assertFalse(tracer.inTrace());
        tracer.asyncSpanEnd(key, null);
    }

    @Test
    public void afterTheSpanEndsTheChainStopsAgain() {
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 42L, 0);
        th.traceReturn(100L);

        assertNull(run());
    }
}
