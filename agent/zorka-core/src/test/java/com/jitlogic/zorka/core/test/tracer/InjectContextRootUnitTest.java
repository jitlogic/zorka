package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static org.junit.Assert.*;

/**
 * {@code injectContext} in a publish Span that is the root of its trace: the Span gets a context of its own and the
 * receiver's parent is that Span, as when the publish Span is nested in another one.
 */
public class InjectContextRootUnitTest extends ZorkaFixture {

    private static final String TID = "0af7651916cd43dd8448eb211c80319c";

    private LTraceHandler th;
    private Map<String, String> carrier;
    private Map<String, Object> rec;

    public InjectContextRootUnitTest() {
        configProperties.setProperty("tracer", "yes");
    }

    @Before
    public void setUp() {
        th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        carrier = new HashMap<String, String>();
        rec = new HashMap<String, Object>();
        rec.put("C", carrier);
    }

    private void rootSpan() {
        th.traceEnter(42, 42L);
        th.traceBegin(sid("JMS"), 42L, 0);
    }

    private void inject(int kind) {
        tracer.injectContext(kind, "C", new MapCarrierAccess()).process(rec);
    }

    private Object attr(String name) {
        return th.realTop().getAttr(sid(name));
    }

    private void assertReceiverIsAChildOfTheRootSpan(int mode) {
        rootSpan();
        inject(DFK_PRODUCER);

        DTraceContext own = th.getDTraceState();
        assertNotNull(own);
        assertSame(own, rec.get(DTRACE));
        assertEquals(0, own.getParentId());
        assertTrue(own.getSpanId() != 0 && own.getTraceId1() != 0);
        assertEquals(mode, own.getFlags() & DFM_MASK);
        assertEquals(DFK_PRODUCER, own.getFlags() & DFK_MASK);
        assertEquals("PRODUCER", attr("span.kind"));

        DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);
        assertNotNull("headers written", received);
        assertEquals(own.getTraceIdHex(), received.getTraceIdHex());
        assertEquals(own.getSpanId(), received.getSpanId());
    }

    @Test
    public void zipkinRootSpanWritesItsOwnIdsAsTheReceiversParent() {
        assertReceiverIsAChildOfTheRootSpan(DFM_ZIPKIN);

        assertEquals(String.format("%016x", th.getDTraceState().getSpanId()), carrier.get("x-b3-spanid"));
        assertEquals("1", carrier.get("x-b3-sampled"));
    }

    @Test
    public void w3cRootSpanWritesItsOwnIdsAsTheReceiversParent() {
        configProperties.setProperty("tracer.propagation", "w3c");
        assertReceiverIsAChildOfTheRootSpan(DFM_W3C);

        assertEquals("00-" + th.getDTraceState().getTraceIdHex() + "-"
                + String.format("%016x", th.getDTraceState().getSpanId()) + "-01", carrier.get("traceparent"));
    }

    @Test
    public void jaegerRootSpanWritesItsOwnIdsAsTheReceiversParent() {
        configProperties.setProperty("tracer.propagation", "jaeger");
        assertReceiverIsAChildOfTheRootSpan(DJM_JAEGER);

        DTraceContext own = th.getDTraceState();
        String[] parts = carrier.get("uber-trace-id").split(":");
        assertEquals(own.getTraceIdHex(), parts[0]);
        assertEquals(String.format("%016x", own.getSpanId()), parts[1]);
        assertEquals("0", parts[2].replaceAll("^0+(?=.)", ""));
    }

    @Test
    public void rootAndNestedSpansGiveTheSameRelationBetweenSpanAndReceiver() {
        rootSpan();
        inject(DFK_PRODUCER);
        DTraceContext rootOwn = th.getDTraceState();
        DTraceContext rootReceived = TraceContextHeaders.parseInbound(carrier::get, null);
        th.traceReturn(100L);

        carrier.clear();
        rec.clear();
        rec.put("C", carrier);
        th.traceEnter(50, 50L);
        th.traceBegin(sid("HTTP"), 50L, 0);
        DTraceContext outer = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0,
                0x2222222222222222L, 1L, DFM_ZIPKIN | F_SAMPLE);
        th.setDTraceState(outer);
        th.traceEnter(51, 51L);
        th.traceBegin(sid("JMS"), 51L, 0);
        inject(DFK_PRODUCER);
        DTraceContext nestedOwn = th.getDTraceState();
        DTraceContext nestedReceived = TraceContextHeaders.parseInbound(carrier::get, null);

        assertEquals(rootOwn.getSpanId(), rootReceived.getSpanId());
        assertEquals(nestedOwn.getSpanId(), nestedReceived.getSpanId());
        assertEquals(rootOwn.getTraceIdHex(), rootReceived.getTraceIdHex());
        assertEquals(nestedOwn.getTraceIdHex(), nestedReceived.getTraceIdHex());
        assertEquals(outer.getSpanId(), nestedOwn.getParentId());
        assertEquals(0, rootOwn.getParentId());
    }

    @Test
    public void publishSpanNestedInASpanWithoutAContextJoinsThatSpansTrace() {
        th.traceEnter(40, 40L);
        th.traceBegin(sid("JOB"), 40L, 0);
        assertNull(th.getDTraceState());
        th.traceEnter(41, 41L);
        th.traceBegin(sid("JMS"), 41L, 0);

        inject(DFK_PRODUCER);

        DTraceContext own = th.getDTraceState();
        assertNotNull(own);
        th.traceReturn(100L);
        DTraceContext outer = th.getDTraceState();
        assertNotNull("the enclosing Span got a context", outer);
        assertEquals(0, outer.getParentId());
        assertEquals(outer.getTraceIdHex(), own.getTraceIdHex());
        assertEquals(outer.getSpanId(), own.getParentId());
        assertTrue(own.getSpanId() != outer.getSpanId());
        assertEquals(DFK_PRODUCER, own.getFlags() & DFK_MASK);

        DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);
        assertNotNull("headers written", received);
        assertEquals(outer.getTraceIdHex(), received.getTraceIdHex());
        assertEquals(own.getSpanId(), received.getSpanId());
    }

    @Test
    public void everyOutboundCallInAContextlessSpanWritesHeadersInThatSpansTrace() {
        th.traceEnter(40, 40L);
        th.traceBegin(sid("JOB"), 40L, 0);
        assertNull(th.getDTraceState());

        DTraceContext[] own = new DTraceContext[3];
        DTraceContext[] received = new DTraceContext[3];
        int[] kinds = {DFK_PRODUCER, DFK_PRODUCER, DFK_CLIENT};
        for (int i = 0; i < kinds.length; i++) {
            carrier.clear();
            rec.clear();
            rec.put("C", carrier);
            th.traceEnter(41 + i, 41L + i);
            th.traceBegin(sid(i < 2 ? "JMS" : "HTTP"), 41L + i, 0);
            inject(kinds[i]);
            own[i] = th.getDTraceState();
            assertFalse("carrier " + i + " is empty", carrier.isEmpty());
            received[i] = TraceContextHeaders.parseInbound(carrier::get, null);
            assertNotNull("headers " + i + " parse", received[i]);
            th.traceReturn(100L + i);
        }

        DTraceContext outer = th.getDTraceState();
        assertNotNull(outer);
        for (int i = 0; i < kinds.length; i++) {
            assertEquals(outer.getTraceIdHex(), received[i].getTraceIdHex());
            assertEquals(outer.getSpanId(), own[i].getParentId());
            assertEquals(own[i].getSpanId(), received[i].getSpanId());
        }
    }

    private void assertNestedCallInADroppedTraceWritesNothing(String propagation) {
        configProperties.setProperty("tracer.propagation", propagation);
        th.traceEnter(40, 40L);
        th.traceBegin(sid("HTTP"), 40L, 0);
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("b3", "0");
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER).process(in);
        assertTrue("inbound trace dropped", th.getDTraceState().hasFlags(F_DROP));
        th.traceEnter(41, 41L);
        th.traceBegin(sid("JMS"), 41L, 0);

        inject(DFK_PRODUCER);

        assertTrue(propagation + " wrote headers in a dropped trace: " + carrier, carrier.isEmpty());
    }

    @Test
    public void zipkinNestedCallInADroppedTraceWritesNothing() {
        assertNestedCallInADroppedTraceWritesNothing("zipkin");
    }

    @Test
    public void w3cNestedCallInADroppedTraceWritesNothing() {
        assertNestedCallInADroppedTraceWritesNothing("w3c");
    }

    @Test
    public void jaegerNestedCallInADroppedTraceWritesNothing() {
        assertNestedCallInADroppedTraceWritesNothing("jaeger");
    }

    /** The receiving Span of an inbound {@code b3: 0} context, which has a random span id but no trace id. */
    private void droppedReceivingSpan(String propagation) {
        configProperties.setProperty("tracer.propagation", propagation);
        th.traceEnter(40, 40L);
        th.traceBegin(sid("HTTP"), 40L, 0);
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("b3", "0");
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER).process(in);
        assertTrue("inbound trace dropped", th.getDTraceState().hasFlags(F_DROP));
    }

    private void assertCallOfADroppedSpanWritesNothing(String propagation) {
        droppedReceivingSpan(propagation);

        inject(DFK_CLIENT);

        assertTrue(propagation + " wrote headers in a dropped trace: " + carrier, carrier.isEmpty());
    }

    @Test
    public void zipkinCallOfADroppedReceivingSpanWritesNothing() {
        assertCallOfADroppedSpanWritesNothing("zipkin");
    }

    @Test
    public void w3cCallOfADroppedReceivingSpanWritesNothing() {
        assertCallOfADroppedSpanWritesNothing("w3c");
    }

    @Test
    public void jaegerCallOfADroppedReceivingSpanWritesNothing() {
        assertCallOfADroppedSpanWritesNothing("jaeger");
    }

    @Test
    public void callInANestedMethodOfADroppedReceivingSpanWritesNothing() {
        droppedReceivingSpan("zipkin");
        th.traceEnter(41, 41L);

        inject(DFK_CLIENT);

        assertTrue("wrote headers in a dropped trace: " + carrier, carrier.isEmpty());
    }

    /** A receiving Span of an inbound {@code b3: 0} context to which {@code dtraceInput} added a propagation mode. */
    private void droppedReceivingSpanWithMode(int mode) {
        th.traceEnter(40, 40L);
        th.traceBegin(sid("HTTP"), 40L, 0);
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("b3", "0");
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER | mode).process(in);
        assertTrue("inbound trace dropped", th.getDTraceState().hasFlags(F_DROP));
    }

    private void nestedSpan(int mid, String marker) {
        th.traceEnter(mid, (long) mid);
        th.traceBegin(sid(marker), (long) mid, 0);
    }

    private void assertNestedCallInADroppedTraceWithModeWritesNothing(int mode) {
        droppedReceivingSpanWithMode(mode);
        nestedSpan(41, "JMS");

        inject(DFK_PRODUCER);

        assertTrue("wrote headers in a dropped trace: " + carrier, carrier.isEmpty());
    }

    @Test
    public void nestedCallInADroppedTraceWithAnAddedZipkinModeWritesNothing() {
        assertNestedCallInADroppedTraceWithModeWritesNothing(DFM_ZIPKIN);
    }

    @Test
    public void nestedCallInADroppedTraceWithAnAddedW3cModeWritesNothing() {
        assertNestedCallInADroppedTraceWithModeWritesNothing(DFM_W3C);
    }

    @Test
    public void nestedCallInADroppedTraceWithAnAddedJaegerModeWritesNothing() {
        assertNestedCallInADroppedTraceWithModeWritesNothing(DJM_JAEGER);
    }

    /** The mode that {@code dtraceOutput} adds is kept by the context of its Span, and by calls nested in it. */
    @Test
    public void nestedCallAfterADroppedOutputWithAnAddedModeWritesNothing() {
        droppedReceivingSpan("zipkin");
        nestedSpan(41, "HTTP");
        tracer.dtraceOutput(0, DFM_W3C | DFK_CLIENT).process(new HashMap<String, Object>());
        nestedSpan(42, "JMS");

        inject(DFK_PRODUCER);

        assertTrue("wrote headers in a dropped trace: " + carrier, carrier.isEmpty());
    }

    @Test
    public void nestedCallInADroppedSingleB3TraceWritesB3Zero() {
        droppedReceivingSpanWithMode(DFM_ZIPKIN | F_B3_HDR);
        nestedSpan(41, "JMS");

        inject(DFK_PRODUCER);

        assertEquals(Collections.singletonMap("b3", "0"), carrier);
    }

    /** Unsampled is not dropped: a context with a trace id is passed on, as unsampled. */
    @Test
    public void callOfAnUnsampledReceivingSpanPassesItsTraceOnAsUnsampled() {
        rootSpan();
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("x-b3-traceid", TID);
        in.put("x-b3-spanid", "b7ad6b7169203331");
        in.put("x-b3-sampled", "0");
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER).process(in);

        inject(DFK_CLIENT);

        assertEquals(TID, carrier.get("x-b3-traceid"));
        assertEquals("0", carrier.get("x-b3-sampled"));
    }

    /**
     * A thread that resumes a handed-off Async Span (WebFlux server Span, {@code subscribeOn(boundedElastic)}) makes a
     * client call nested in it: the Async Span's context was made without a propagation mode, so the call's context
     * gets the mode of {@code tracer.propagation} and the headers are written.
     */
    private void assertClientCallInAResumedAsyncSpanWritesHeaders(int mode) {
        Object key = new Object();
        tracer.asyncSpanBeginFrom("http", key, null, null);
        th.traceEnter(49, 49L);
        tracer.resumeContext(key, "async");
        th.traceEnter(50, 50L);
        th.traceBegin(sid("HTTP"), 50L, 0);
        DTraceContext parent = th.parentDTraceState();
        assertNotNull("the resumed Span has a context", parent);

        inject(DFK_CLIENT);

        DTraceContext own = th.getDTraceState();
        assertNotNull(own);
        assertEquals(mode, own.getFlags() & DFM_MASK);
        DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);
        assertNotNull("headers written: " + carrier, received);
        assertEquals(own.getTraceIdHex(), received.getTraceIdHex());
        assertEquals(own.getSpanId(), received.getSpanId());
        assertTrue(own.getParentId() != 0);
        assertEquals("the call is a child of the resumed Span", parent.getSpanId(), own.getParentId());
        assertEquals("the resumed Span's trace", parent.getTraceIdHex(), own.getTraceIdHex());
    }

    @Test
    public void zipkinClientCallInAResumedAsyncSpanWritesHeaders() {
        assertClientCallInAResumedAsyncSpanWritesHeaders(DFM_ZIPKIN);
        assertNotNull(carrier.get("x-b3-traceid"));
    }

    @Test
    public void w3cClientCallInAResumedAsyncSpanWritesHeaders() {
        configProperties.setProperty("tracer.propagation", "w3c");
        assertClientCallInAResumedAsyncSpanWritesHeaders(DFM_W3C);
        assertNotNull(carrier.get("traceparent"));
    }

    @Test
    public void clientCallInASpanThatHandedWorkOffWritesHeaders() {
        configProperties.setProperty("tracer.propagation", "w3c");
        rootSpan();
        tracer.handOffContext(new Object());
        assertNotNull("the hand-off gave the Span a context", th.getDTraceState());
        assertEquals(0, th.getDTraceState().getFlags() & DFM_MASK);
        th.traceEnter(50, 50L);
        th.traceBegin(sid("HTTP"), 50L, 0);

        inject(DFK_CLIENT);

        DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);
        assertNotNull("headers written: " + carrier, received);
        assertEquals(th.getDTraceState().getTraceIdHex(), received.getTraceIdHex());
        assertEquals(th.getDTraceState().getSpanId(), received.getSpanId());
        assertEquals(DFM_W3C, th.getDTraceState().getFlags() & DFM_MASK);
    }

    @Test
    public void clientCallInADroppedHandedOffSpanWritesNothing() {
        rootSpan();
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("b3", "0");
        tracer.dtraceInput(DFM_ZIPKIN, DFK_SERVER).process(in);
        assertTrue(th.getDTraceState().hasFlags(F_DROP));
        tracer.handOffContext(new Object());
        th.traceEnter(50, 50L);
        th.traceBegin(sid("HTTP"), 50L, 0);

        inject(DFK_CLIENT);

        assertTrue("wrote headers in a dropped trace: " + carrier, carrier.isEmpty());
    }

    @Test
    public void withoutAnyCurrentSpanNothingIsWritten() {
        th.traceEnter(42, 42L);

        inject(DFK_PRODUCER);

        assertNull(rec.get(DTRACE));
        assertTrue(carrier.isEmpty());
    }

    @Test
    public void rootSpanWithAContextAlreadyKeepsIt() {
        rootSpan();
        DTraceContext own = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0,
                0x3333333333333333L, 1L, DFM_W3C | F_SAMPLE);
        th.setDTraceState(own);

        inject(DFK_PRODUCER);

        assertSame(own, th.getDTraceState());
        assertEquals(TID, TraceContextHeaders.parseInbound(carrier::get, null).getTraceIdHex());
        assertEquals(0x3333333333333333L, TraceContextHeaders.parseInbound(carrier::get, null).getSpanId());
    }

    /**
     * An Async Span begun inside a publish Span names the Span's context as its parent before the publish injects
     * from a method nested in the Span: injection keeps that context, so the receiver and the Async Span have the
     * same parent.
     */
    private void assertContextNamedByAnAsyncChildIsKept(boolean outerContext) {
        configProperties.setProperty("tracer.propagation", "w3c");
        if (outerContext) {
            th.traceEnter(50, 50L);
            th.traceBegin(sid("HTTP"), 50L, 0);
            th.setDTraceState(new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0,
                    0x2222222222222222L, 1L, DFM_W3C | F_SAMPLE));
        }
        rootSpan();
        DTraceContext named = th.currentSpanContext();
        th.traceEnter(43, 43L);

        inject(DFK_PRODUCER);

        assertSame(named, th.getDTraceState());
        DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);
        assertNotNull("headers written", received);
        assertEquals(named.getTraceIdHex(), received.getTraceIdHex());
        assertEquals(named.getSpanId(), received.getSpanId());
        assertEquals(DFM_W3C, named.getFlags() & DFM_MASK);
        if (outerContext) {
            assertEquals(0x2222222222222222L, named.getParentId());
        }
    }

    @Test
    public void rootSpanKeepsTheContextAnAsyncChildNamedWhenANestedMethodInjects() {
        assertContextNamedByAnAsyncChildIsKept(false);
    }

    @Test
    public void nestedSpanKeepsTheContextAnAsyncChildNamedWhenANestedMethodInjects() {
        assertContextNamedByAnAsyncChildIsKept(true);
    }

    /**
     * The context an Async child names (made by {@code currentSpanContext}) keeps the enclosing Span's trace state and
     * baggage, so injecting it writes them as a child context of the enclosing Span would.
     */
    private Map<String, String> injectFromAContextNamedUnder(String propagation, int mode) {
        configProperties.setProperty("tracer.propagation", propagation);
        th.traceEnter(50, 50L);
        th.traceBegin(sid("HTTP"), 50L, 0);
        DTraceContext outer = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0,
                0x2222222222222222L, 1L, mode | F_SAMPLE);
        outer.setTraceState("vendor=abc");
        outer.getBaggage().put("tenant", "t1");
        th.setDTraceState(outer);
        rootSpan();
        DTraceContext named = th.currentSpanContext();
        th.traceEnter(43, 43L);

        inject(DFK_PRODUCER);

        assertSame(named, th.getDTraceState());
        assertEquals("vendor=abc", named.getTraceState());
        assertEquals("t1", named.getBaggage().get("tenant"));
        assertNotSame("baggage is a copy", outer.getBaggage(), named.getBaggage());
        return carrier;
    }

    @Test
    public void w3cContextNamedByAnAsyncChildKeepsTheUpstreamTraceState() {
        Map<String, String> c = injectFromAContextNamedUnder("w3c", DFM_W3C);

        assertEquals("vendor=abc", c.get("tracestate"));
        assertEquals(th.getDTraceState().getSpanId(), TraceContextHeaders.parseInbound(c::get, null).getSpanId());
    }

    @Test
    public void jaegerContextNamedByAnAsyncChildKeepsTheUpstreamBaggage() {
        Map<String, String> c = injectFromAContextNamedUnder("jaeger", DJM_JAEGER);

        assertEquals("t1", c.get("uberctx-tenant"));
    }

    @Test
    public void nestedMethodInASpanWithAnInboundContextInjectsThatContextUnchanged() {
        configProperties.setProperty("tracer.propagation", "w3c");
        th.traceEnter(40, 40L);
        th.traceBegin(sid("HTTP"), 40L, 0);
        Map<String, Object> in = new HashMap<String, Object>();
        in.put("traceparent", "00-" + TID + "-b7ad6b7169203331-01");
        tracer.dtraceInput(DFM_W3C, DFK_SERVER).process(in);
        DTraceContext server = th.getDTraceState();
        long serverSpan = server.getSpanId();
        long serverParent = server.getParentId();
        th.traceEnter(41, 41L);

        inject(DFK_CLIENT);

        assertSame(server, th.getDTraceState());
        assertEquals(serverSpan, server.getSpanId());
        assertEquals(serverParent, server.getParentId());
        DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);
        assertNotNull("headers written", received);
        assertEquals(TID, received.getTraceIdHex());
        assertEquals(serverSpan, received.getSpanId());
    }

    @Test
    public void sameSpanInjectingTwiceWritesTheSameContextBothTimes() {
        configProperties.setProperty("tracer.propagation", "w3c");
        rootSpan();
        th.traceEnter(43, 43L);
        inject(DFK_PRODUCER);
        DTraceContext first = th.getDTraceState();
        String firstHeader = carrier.get("traceparent");
        th.traceReturn(60L);

        carrier.clear();
        rec.clear();
        rec.put("C", carrier);
        th.traceEnter(44, 44L);
        inject(DFK_PRODUCER);

        assertSame(first, th.getDTraceState());
        assertNotNull(firstHeader);
        assertEquals(firstHeader, carrier.get("traceparent"));
        assertEquals(0, first.getParentId());
    }

    @Test
    public void rootSpanWithASingleB3ContextWritesTheSingleHeader() {
        rootSpan();
        DTraceContext own = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0,
                0x3333333333333333L, 1L, DFM_ZIPKIN | F_B3_HDR | F_SAMPLE);
        th.setDTraceState(own);

        inject(DFK_PRODUCER);

        assertEquals(TID + "-3333333333333333-1", carrier.get("b3"));
        assertEquals(1, carrier.size());
        DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);
        assertEquals(0x3333333333333333L, received.getSpanId());
    }

    @Test
    public void headerTheCarrierAlreadyHoldsIsNotOverwrittenAndBecomesALink() {
        rootSpan();
        carrier.put("traceparent", "00-" + TID + "-b7ad6b7169203331-01");

        inject(DFK_PRODUCER);

        assertEquals("00-" + TID + "-b7ad6b7169203331-01", carrier.get("traceparent"));
        assertEquals(TID + "-b7ad6b7169203331", attr("zorka.links"));
    }
}
