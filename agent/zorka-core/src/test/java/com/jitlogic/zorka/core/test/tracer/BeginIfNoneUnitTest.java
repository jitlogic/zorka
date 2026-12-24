package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import static org.junit.Assert.*;

/** {@code traceBeginIfNone()} with the local tracer. */
public class BeginIfNoneUnitTest extends ZorkaFixture {

    private static final long CONFIGURED = 77000000L;

    private LTraceHandler th;
    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;
    private long savedMinTraceTime;

    public BeginIfNoneUnitTest() {
        configProperties.setProperty("tracer", "yes");
    }

    @Before
    public void setUp() {
        savedMinTraceTime = TraceMarker.getMinTraceTime();
        TraceMarker.setMinTraceTime(CONFIGURED);
        th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
    }

    @After
    public void tearDown() {
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        TraceMarker.setMinTraceTime(savedMinTraceTime);
    }

    /** Errors the tracer logged; the agent's other threads log too. */
    private int tracerErrors() {
        int n = 0;
        for (MemoryTrapper.TrapperMessage m : trapper.drain()) {
            if (m.getLogLevel() == ZorkaLogLevel.ERROR && m.getTag().contains("LTraceHandler")) {
                n++;
            }
        }
        return n;
    }

    private String spanType() {
        return symbols.symbolName(th.realTop().getMarker().getTraceId());
    }

    @Test
    public void beginsASpanOnAFrameWithoutOne() {
        th.traceEnter(42, 1L);

        assertTrue(tracer.traceBeginIfNone("APP", -1));

        assertTrue(th.realTop().hasFlag(TraceRecord.TRACE_BEGIN));
        assertEquals("APP", spanType());
        assertEquals("limit as configured", CONFIGURED, th.realTop().getMarker().getMinimumTime());
    }

    @Test
    public void leavesAFrameThatHasASpanAloneAndLogsNothing() {
        th.traceEnter(42, 1L);
        tracer.traceBegin("HTTP", 5);

        assertFalse(tracer.traceBeginIfNone("APP", 0));

        assertEquals("HTTP", spanType());
        assertEquals("limit of the other Span", 5, th.realTop().getMarker().getMinimumTime());
        assertEquals(0, tracerErrors());
        tracer.traceBegin("APP", 0);
        assertEquals("traceBegin() still logs one", 1, tracerErrors());
    }

    @Test
    public void beginsANestedSpanInAMethodCalledFromASpan() {
        th.traceEnter(42, 1L);
        tracer.traceBegin("HTTP", 5);
        th.traceEnter(43, 2L);

        assertTrue(tracer.traceBeginIfNone("APP", -1));

        assertEquals("APP", spanType());
        assertEquals("limit inherited", 5, th.realTop().getMarker().getMinimumTime());
    }

    @Test
    public void zeroMinimumTimeKeepsEverySpan() {
        th.traceEnter(42, 1L);

        assertTrue(tracer.traceBeginIfNone("APP", 0));

        assertEquals(0, th.realTop().getMarker().getMinimumTime());
    }

    @Test
    public void beginsNothingWithoutATracedMethod() {
        assertFalse(tracer.traceBeginIfNone("APP", -1));

        assertFalse(tracer.inTrace());
        assertEquals(0, tracerErrors());
    }
}
