package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.stracer.STracer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code ifInTrace()} and {@code inTrace()} with the streaming tracer. */
public class InTraceStreamingUnitTest extends ZorkaFixture {

    public InTraceStreamingUnitTest() {
        configProperties.setProperty("tracer", "yes");
        configProperties.setProperty("tracer.type", "streaming");
    }

    @Test
    public void streamingTracerStopsOutsideATraceAndPassesInsideOne() {
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return true;
            }
        });
        assertTrue(agentInstance.getTracer() instanceof STracer);
        TraceHandler h = agentInstance.getTracer().getHandler();
        Map<String, Object> rec = new HashMap<String, Object>();

        assertNull(tracer.ifInTrace().process(rec));
        assertFalse(tracer.inTrace());

        h.traceEnter(10, 1 << 16);
        assertNull(tracer.ifInTrace().process(rec));

        h.traceBegin(sid("HTTP"), 11, 0);
        assertSame(rec, tracer.ifInTrace().process(rec));
        assertTrue(tracer.inTrace());

        h.traceEnter(12, 3 << 16);
        assertTrue(tracer.inTrace());
        h.traceReturn(4 << 16);
        h.traceReturn(5 << 16);
        assertNull(tracer.ifInTrace().process(rec));

        h.traceEnter(13, 6 << 16);
        h.traceBegin(sid("JMS"), 14, 0);
        assertSame(rec, tracer.ifInTrace().process(rec));
        assertTrue(tracer.inTrace());
    }
}
