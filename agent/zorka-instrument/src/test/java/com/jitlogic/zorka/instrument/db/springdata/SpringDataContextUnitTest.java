package com.jitlogic.zorka.instrument.db.springdata;

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.TracerLib;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** The trace context of the repository Span: it is a link of its Trace, between the Span around it and its store Spans. */
public class SpringDataContextUnitTest extends SpringDataTestBase {

    /** The outer Span is one of an HTTP server, with a context of its own. */
    private boolean server;

    @Override
    SpyDefArg[] outerSpan(TracerLib tracer) {
        return server
            ? new SpyDefArg[]{tracer.begin("http", 0), tracer.dtraceInput(TracerLib.DFM_W3C, Tracer.DFK_SERVER)}
            : super.outerSpan(tracer);
    }

    private void startDistributed(boolean server) {
        this.server = server;
        start("tracer.distributed", "yes");
    }

    private static DTraceContext context(TraceRecord span) {
        DTraceContext ret = span.getMarker().getDstate();
        assertNotNull("no context on " + span, ret);
        return ret;
    }

    private static void assertChild(TraceRecord parent, TraceRecord child) {
        DTraceContext p = context(parent);
        DTraceContext c = context(child);
        assertEquals(p.getTraceId1(), c.getTraceId1());
        assertEquals(p.getTraceId2(), c.getTraceId2());
        assertEquals(p.getSpanId(), c.getParentId());
        assertNotEquals(p.getSpanId(), c.getSpanId());
    }

    private void assertComponent(TraceRecord repository) {
        assertNotNull("a repository Span", attr(repository, KIND));
        assertEquals(Tracer.DFK_COMPONENT, context(repository).getFlags() & TracerLib.DFK_MASK);
        assertEquals("COMPONENT", attr(repository, "span.kind"));
    }

    private void assertOuterRepositoryStatement() {
        traced(() -> repository("findById", null, sql(1)));
        List<TraceRecord> spans = spans();
        assertEquals(3, spans.size());
        assertChild(spans.get(2), spans.get(1));
        assertChild(spans.get(1), spans.get(0));
        assertComponent(spans.get(1));
        assertEquals("CLIENT", attr(spans.get(0), "span.kind"));
        assertNoSpyErrors();
    }

    @Test
    public void theCallIsBetweenTheServerSpanAndItsStatement() {
        startDistributed(true);
        assertOuterRepositoryStatement();
    }

    @Test
    public void theCallIsBetweenASpanWithoutAContextAndItsStatement() {
        startDistributed(false);
        assertOuterRepositoryStatement();
    }

    @Test
    public void aCallOutsideAnySpanBeginsTheTrace() {
        startDistributed(false);
        repository("findById", null, sql(1));
        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertEquals(0, context(spans.get(1)).getParentId());
        assertChild(spans.get(1), spans.get(0));
        assertComponent(spans.get(1));
        assertNoSpyErrors();
    }

    @Test
    public void aCallWithoutAStatementIsInTheTraceOfTheServerSpan() {
        startDistributed(true);
        traced(() -> repository("findById", null, () -> null));
        List<TraceRecord> spans = spans();
        assertEquals(2, spans.size());
        assertChild(spans.get(1), spans.get(0));
        assertComponent(spans.get(0));
        assertNoSpyErrors();
    }

    @Test
    public void aCallInsideACallIsItsChild() {
        startDistributed(true);
        traced(() -> repository("findByName", "SimpleJpaQuery",
            () -> repository("findByItem", "PartTreeJpaQuery", sql(1))));
        List<TraceRecord> spans = spans();
        assertEquals(4, spans.size());
        assertChild(spans.get(3), spans.get(2));
        assertChild(spans.get(2), spans.get(1));
        assertChild(spans.get(1), spans.get(0));
        assertComponent(spans.get(1));
        assertComponent(spans.get(2));
        assertNoSpyErrors();
    }

    @Test
    public void withoutDistributedTracingTheCallHasNoContext() {
        start("tracer.distributed", "no");
        traced(() -> repository("findById", null, sql(1)));
        TraceRecord repository = spans().get(1);
        assertEquals("fragment", attr(repository, KIND));
        assertNull(repository.getMarker().getDstate());
        assertNull(attr(repository, "span.kind"));
        assertNoSpyErrors();
    }
}
