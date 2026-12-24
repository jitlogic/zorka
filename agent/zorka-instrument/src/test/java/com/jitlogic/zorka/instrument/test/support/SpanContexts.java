package com.jitlogic.zorka.instrument.test.support;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

/** Assertions on the trace contexts of emitted Spans. */
public final class SpanContexts {

    private SpanContexts() {
    }

    /** {@code child} stays in the Trace of {@code parent}, with {@code parent} as its parent. */
    public static void assertChild(TraceRecord parent, TraceRecord child) {
        assertChild(parent.getMarker().getDstate(), child.getMarker().getDstate());
    }

    /** As {@link #assertChild(TraceRecord, TraceRecord)}, for the contexts of the two Spans. */
    public static void assertChild(DTraceContext p, DTraceContext c) {
        assertNotNull("context of the enclosing Span", p);
        assertNotNull("context of the Span", c);
        assertEquals("trace id", p.getTraceIdHex(), c.getTraceIdHex());
        assertEquals("parent id", p.getSpanId(), c.getParentId());
        assertNotEquals("a span id of its own", p.getSpanId(), c.getSpanId());
    }
}
