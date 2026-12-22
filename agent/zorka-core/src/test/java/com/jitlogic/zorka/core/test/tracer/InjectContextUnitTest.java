package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static org.junit.Assert.*;

/** {@code Tracer.injectContext} on the local tracer, with a map-backed carrier, inside a client Span. */
public class InjectContextUnitTest extends ZorkaFixture {

    private static final String TID = "0af7651916cd43dd8448eb211c80319c";
    private static final String SID = "b7ad6b7169203331";
    private static final String TRACEPARENT = "00-" + TID + "-" + SID + "-01";

    private LTraceHandler th;
    private Map<String, String> carrier;
    private Map<String, Object> rec;

    @Before
    public void begin() {
        th = ((LTracer) agentInstance.getTracer()).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        carrier = new HashMap<String, String>();
        rec = new HashMap<String, Object>();
        rec.put("C", carrier);
    }

    private void parent(int flags) {
        DTraceContext parent = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0,
                0x2222222222222222L, 1L, flags);
        rec.put(DTRACE, parent);
    }

    private void inject(int kind, CarrierAccess access) {
        tracer.injectContext(kind, "C", access).process(rec);
    }

    private DTraceContext child() {
        return (DTraceContext) rec.get(DTRACE);
    }

    private Object attr(String name) {
        return th.realTop().getAttr(sid(name));
    }

    @Test
    public void emptyCarrierGetsZipkinMultiHeaders() {
        parent(DFM_ZIPKIN | F_SAMPLE);
        inject(DFK_CLIENT, new MapCarrierAccess());

        assertEquals(TID, carrier.get("x-b3-traceid"));
        assertEquals(String.format("%016x", child().getSpanId()), carrier.get("x-b3-spanid"));
        assertEquals("2222222222222222", carrier.get("x-b3-parentspanid"));
        assertEquals("1", carrier.get("x-b3-sampled"));
        assertEquals(4, carrier.size());
        assertEquals("CLIENT", attr("span.kind"));
    }

    @Test
    public void emptyCarrierGetsSingleB3Header() {
        parent(DFM_ZIPKIN | F_B3_HDR | F_SAMPLE);
        inject(DFK_CLIENT, new MapCarrierAccess());

        assertEquals(TID + "-" + String.format("%016x", child().getSpanId()) + "-1-2222222222222222", carrier.get("b3"));
        assertEquals(1, carrier.size());
    }

    @Test
    public void emptyCarrierGetsJaegerHeaderAndBaggage() {
        parent(DJM_JAEGER | F_SAMPLE);
        child0().getBaggage().put("user", "bob");
        inject(DFK_CLIENT, new MapCarrierAccess());

        assertEquals(TID + ":" + String.format("%016x", child().getSpanId()) + ":2222222222222222:"
                + String.format("%02x", child().getFlags() & 0xff), carrier.get("uber-trace-id"));
        assertEquals("bob", carrier.get("uberctx-user"));
        assertEquals(2, carrier.size());
    }

    private DTraceContext child0() {
        return (DTraceContext) rec.get(DTRACE);
    }

    @Test
    public void emptyCarrierGetsW3cHeadersAndProducerKind() {
        parent(DFM_W3C | F_SAMPLE);
        child0().setTraceState("vendor=x");
        inject(DFK_PRODUCER, new MapCarrierAccess());

        assertEquals("00-" + TID + "-" + String.format("%016x", child().getSpanId()) + "-"
                + String.format("%02x", child().getFlags() & 0xff), carrier.get("traceparent"));
        assertEquals("vendor=x", carrier.get("tracestate"));
        assertEquals("PRODUCER", attr("span.kind"));
    }

    @Test
    public void receiverParentIsTheClientSpanInEveryMode() {
        int[] modes = {DFM_ZIPKIN | F_SAMPLE, DFM_ZIPKIN | F_B3_HDR | F_SAMPLE, DFM_W3C | F_SAMPLE, DJM_JAEGER | F_SAMPLE};
        for (int mode : modes) {
            carrier.clear();
            parent(mode);
            inject(DFK_CLIENT, new MapCarrierAccess());

            DTraceContext received = TraceContextHeaders.parseInbound(carrier::get, null);

            assertNotNull("mode " + mode, received);
            assertEquals("mode " + mode, child().getSpanId(), received.getSpanId());
            assertEquals("mode " + mode, TID, received.getTraceIdHex());
        }
    }

    @Test
    public void headerTheCarrierAlreadyHoldsIsNotOverwritten() {
        parent(DFM_ZIPKIN | F_SAMPLE);
        carrier.put("x-b3-sampled", "0");
        inject(DFK_CLIENT, new MapCarrierAccess());

        assertEquals("0", carrier.get("x-b3-sampled"));
        assertEquals(TID, carrier.get("x-b3-traceid"));
        assertEquals(String.format("%016x", child().getSpanId()), carrier.get("x-b3-spanid"));
        assertEquals("2222222222222222", carrier.get("x-b3-parentspanid"));
        assertEquals(4, carrier.size());
    }

    @Test
    public void tracestateTheCarrierAlreadyHoldsIsNotOverwritten() {
        parent(DFM_W3C | F_SAMPLE);
        child0().setTraceState("vendor=x");
        carrier.put("tracestate", "app=y");
        inject(DFK_CLIENT, new MapCarrierAccess());

        assertEquals("app=y", carrier.get("tracestate"));
        assertEquals("00-" + TID + "-" + String.format("%016x", child().getSpanId()) + "-"
                + String.format("%02x", child().getFlags() & 0xff), carrier.get("traceparent"));
    }

    @Test
    public void childContextBecomesTheStateOfTheSpan() {
        parent(DFM_W3C | F_SAMPLE);
        inject(DFK_CLIENT, new MapCarrierAccess());

        assertSame(child(), th.getDTraceState());
        assertNotEquals(0x2222222222222222L, child().getSpanId());
        assertEquals(0x2222222222222222L, child().getParentId());
    }

    private void assertExistingKept(String name, String value, String... more) {
        parent(DFM_W3C | F_SAMPLE);
        carrier.put(name, value);
        for (int i = 0; i < more.length; i += 2) carrier.put(more[i], more[i + 1]);
        int size = carrier.size();

        inject(DFK_CLIENT, new MapCarrierAccess());

        assertEquals(value, carrier.get(name));
        assertEquals("no header added", size, carrier.size());
        assertEquals(TID + "-" + SID, attr("zorka.links"));
        assertEquals("CLIENT", attr("span.kind"));
        assertNotNull(attr("zorka.links"));
    }

    @Test
    public void existingTraceparentIsKeptAndLinked() {
        assertExistingKept("traceparent", TRACEPARENT);
    }

    @Test
    public void existingB3IsKeptAndLinked() {
        assertExistingKept("b3", TID + "-" + SID + "-1");
    }

    @Test
    public void existingMultiB3IsKeptAndLinked() {
        assertExistingKept("x-b3-traceid", TID, "x-b3-spanid", SID);
        assertEquals(SID, carrier.get("x-b3-spanid"));
    }

    @Test
    public void existingUberTraceIdIsKeptAndLinked() {
        assertExistingKept("uber-trace-id", TID + ":" + SID + ":0000000000000000:01");
    }

    @Test
    public void existingUnparseableContextIsKeptWithoutLink() {
        parent(DFM_W3C | F_SAMPLE);
        carrier.put("traceparent", "garbage");

        inject(DFK_CLIENT, new MapCarrierAccess());

        assertEquals(1, carrier.size());
        assertEquals("garbage", carrier.get("traceparent"));
        assertNull(attr("zorka.links"));
    }

    @Test
    public void throwingSetIsSkippedAndSpanIsStillRecorded() {
        parent(DFM_W3C | F_SAMPLE);
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        inject(DFK_CLIENT, new MapCarrierAccess(false, true));

        assertTrue(carrier.isEmpty());
        assertNotNull(child());
        assertEquals("CLIENT", attr("span.kind"));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    /** {@code getMessage} throws, so {@code toString} does too: the exception cannot be printed. */
    private static class Hostile extends RuntimeException {
        @Override
        public String getMessage() {
            throw new IllegalStateException("hostile");
        }
    }

    @Test
    public void setThrowingAnExceptionThatCannotBePrintedIsSkippedToo() {
        parent(DFM_W3C | F_SAMPLE);
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        inject(DFK_CLIENT, new MapCarrierAccess() {
            @Override
            public void set(Object carrier, String name, String value) {
                throw new Hostile();
            }
        });

        assertTrue(carrier.isEmpty());
        assertNotNull(child());
        assertEquals("CLIENT", attr("span.kind"));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    @Test
    public void throwingGetIsSkippedAndSpanIsStillRecorded() {
        parent(DFM_W3C | F_SAMPLE);
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        inject(DFK_CLIENT, new MapCarrierAccess(true, false));

        assertTrue(carrier.isEmpty());
        assertNotNull(child());
        assertEquals("CLIENT", attr("span.kind"));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    @Test
    public void nullCarrierFieldMakesContextAndKindOnly() {
        parent(DFM_W3C | F_SAMPLE);

        tracer.injectContext(DFK_CLIENT, null, null).process(rec);

        assertNotNull(child());
        assertSame(child(), th.getDTraceState());
        assertEquals("CLIENT", attr("span.kind"));
        assertTrue(carrier.isEmpty());
    }

    @Test
    public void absentCarrierInRecordWritesNothing() {
        parent(DFM_W3C | F_SAMPLE);
        rec.remove("C");

        inject(DFK_CLIENT, new MapCarrierAccess());

        assertNotNull(child());
        assertTrue(carrier.isEmpty());
    }

    @Test
    public void withoutASpanNothingHappens() {
        th.traceReturn(100L); // a Span that is the root of its trace gets a context: InjectContextRootUnitTest
        inject(DFK_CLIENT, new MapCarrierAccess());

        assertNull(rec.get(DTRACE));
        assertTrue(carrier.isEmpty());
        assertNull(attr("span.kind"));
    }

    @Test
    public void nonContextValueInDtraceFieldIsIgnored() {
        rec.put(DTRACE, "not a context");

        inject(DFK_CLIENT, new MapCarrierAccess());

        assertTrue("the value is replaced by the Span's own context", rec.get(DTRACE) instanceof DTraceContext);
        assertSame(th.getDTraceState(), rec.get(DTRACE));
        assertEquals(child().getTraceIdHex(), TraceContextHeaders.parseInbound(carrier::get, null).getTraceIdHex());
        assertEquals(child().getSpanId(), TraceContextHeaders.parseInbound(carrier::get, null).getSpanId());
    }
}
