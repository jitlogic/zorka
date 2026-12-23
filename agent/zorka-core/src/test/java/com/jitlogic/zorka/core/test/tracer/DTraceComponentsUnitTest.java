package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.spy.plugins.TraceContextHeaders;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;

import org.junit.Test;

import static com.jitlogic.zorka.core.spy.TracerLib.*;
import static org.junit.Assert.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class DTraceComponentsUnitTest extends ZorkaFixture {

    @Test
    public void testTraceInputOutputProcessingInitialTraceJaeger() {
        SpyProcessor dti = tracer.dtraceInput(DJM_JAEGER, DFK_SERVER);

        Map<String,Object> r1 = new HashMap<String, Object>();
        r1.put("T1", 100L);

        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 24L, 0);

        assertSame(r1, dti.process(r1));

        DTraceContext ds1 = th.getDTraceState();
        assertNotNull(ds1);

        assertNotEquals(0, ds1.getTraceId1());
        assertNotEquals(0, ds1.getTraceId2());
        assertNotNull(ds1.getTraceIdHex());
        assertNotEquals(0, ds1.getSpanId());
        assertNotNull(ds1.getSpanIdHex());
        assertEquals(0, ds1.getParentId());
        assertNotEquals(0, ds1.getTstart());



        SpyProcessor dto = tracer.dtraceOutput(0, 0);
        Map<String,Object> r2 = new HashMap<String, Object>();

        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        dto.process(r2);

        DTraceContext ds2 = th.getDTraceState();
        assertNotNull(ds2);

        String dh2 = (String)r2.get(DH_UBER_TID);

    }

    @Test
    public void testTraceInputProcessingContinuationJaeger() {
        SpyProcessor dti = tracer.dtraceInput(-1, DFK_SERVER);

        Map<String,Object> rec = new HashMap<String, Object>();
        rec.put(DH_UBER_TID, "6e05fa04e3167fd5406bbcb9245dc73e:bb153ab2e12b8b15:aa153ab2e12b8b15:00");

        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 24L, 0);

        assertSame(rec, dti.process(rec));


        DTraceContext ds = th.getDTraceState();

        assertNotNull(ds);
        assertEquals("6e05fa04e3167fd5406bbcb9245dc73e", ds.getTraceIdHex());

        TraceRecord tr = ((LTracer)(agentInstance.getTracer())).getLtHandler().realTop();
        assertNotNull(tr);
    }

    // TODO continuation dla zipkin

    // TODO continuation dla zipkin/b3

    // TODO continuation dla w3c

    // TODO test na flagę SAMPLED=1

    // TODO test na flagę SAMPLED=0

    // TODO test na flagę DEBUG=1

//
//    @Test
//    public void testTraceOutputProcessing() {
//        ThreadLocal<DTraceState> tlds = (ThreadLocal<DTraceState>)util.getField(tracer, "dtraceLocal");
//        DTraceState ds = new DTraceState(UUID.randomUUID().toString(), "_1",  42L,-1);
//        tlds.set(ds);
//
//        Map<String,Object> rec = new HashMap<String, Object>();
//        SpyProcessor dto = tracer.dtraceOutput();
//
//        assertSame(rec, dto.process(rec));
//
//        DTraceState ds1 = (DTraceState)rec.get("DTRACE");
//        assertSame(ds1, ds);
//
//        assertEquals("_1_1", rec.get("DTRACE_OUT"));
//
//        TraceRecord tr = ((LTracer)(agentInstance.getTracer())).getLtHandler().realTop();
//        assertNotNull(tr);
//        assertEquals(ds.getUuid(), tr.getAttr(symbols.symbolId("DTRACE_UUID")));
//        assertEquals(ds.getUuid() + "_1_1", tr.getAttr(symbols.symbolId("DTRACE_OUT")));
//    }
//
//    @Test
//    public void testTraceOutputWithThresholdData() {
//        ThreadLocal<DTraceState> tlds = (ThreadLocal<DTraceState>)util.getField(tracer, "dtraceLocal");
//        DTraceState ds = new DTraceState(UUID.randomUUID().toString(), "_1",  42000000L,100);
//        tlds.set(ds);
//
//        Map<String,Object> rec = new HashMap<String, Object>();
//        rec.put("T1", 92000000L);
//
//        SpyProcessor dto = tracer.dtraceOutput();
//
//        assertSame(rec, dto.process(rec));
//        assertEquals(50L, rec.get("DTRACE_XTT"));
//    }
//
//    @Test
//    public void testCleanupForceSubmit() {
//        ThreadLocal<DTraceState> tlds = (ThreadLocal<DTraceState>)util.getField(tracer, "dtraceLocal");
//        DTraceState ds = new DTraceState(UUID.randomUUID().toString(), "_1",  42L,10);
//        tlds.set(ds);
//
//        Map<String,Object> rec = new HashMap<String, Object>();
//        rec.put("T1", 100L);
//        rec.put("T2", 100000000L);
//
//        SpyProcessor dtc = tracer.dtraceClean();
//
//        agentInstance.getTracer().getHandler().traceBegin(symbols.symbolId("HTTP"), 100, 0);
//        assertSame(rec, dtc.process(rec));
//
//        TraceRecord tr = ((LTracer)(agentInstance.getTracer())).getLtHandler().realTop();
//        assertNotNull(tr);
//        assertNotNull(tr.getMarker());
//
//        assertTrue(0 != (tr.getMarker().getFlags() & LTracerLib.SUBMIT_TRACE));
//    }

    // TODO dokładniejsze testowanie

    // Header formats written by dtraceOutput, pinned from the child context it puts into the record

    private Map<String, Object> outputOf(int modeFlags, int extraFlags) {
        DTraceContext parent = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0x1111111111111111L,
                0x2222222222222222L, 1L, modeFlags | extraFlags);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(DTRACE, parent);
        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        tracer.dtraceOutput(0, DFK_CLIENT).process(rec);
        return rec;
    }

    @Test
    public void testOutputOfADroppedContextWritesNoHeadersInAnyMode() {
        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        for (int mode : new int[]{DFM_ZIPKIN, DFM_W3C, DJM_JAEGER}) {
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put(DTRACE, TraceContextHeaders.dropTrace());

            tracer.dtraceOutput(0, mode | DFK_CLIENT).process(rec);

            assertEquals("wrote headers in a dropped trace: " + rec,
                    Collections.singleton(DTRACE), rec.keySet());
        }
    }

    @Test
    public void testOutputOfADroppedContextInTheSingleHeaderFormWritesB3Zero() {
        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(DTRACE, TraceContextHeaders.dropTrace());

        tracer.dtraceOutput(0, DFM_ZIPKIN | F_B3_HDR | DFK_CLIENT).process(rec);

        assertEquals("0", rec.get("b3"));
        assertEquals("only b3: " + rec, 2, rec.size());
    }

    @Test
    public void testOutputZipkinMultiHeaders() {
        Map<String, Object> rec = outputOf(DFM_ZIPKIN, F_SAMPLE);
        DTraceContext ds = (DTraceContext) rec.get(DTRACE);

        assertEquals("0af7651916cd43dd8448eb211c80319c", rec.get("x-b3-traceid"));
        assertEquals(String.format("%016x", ds.getSpanId()), rec.get("x-b3-spanid"));
        assertEquals("2222222222222222", ds.getParentIdHex());
        assertEquals("2222222222222222", rec.get("x-b3-parentspanid"));
        assertEquals("1", rec.get("x-b3-sampled"));
        assertNull(rec.get("b3"));
        assertEquals(DFM_ZIPKIN | F_SAMPLE | DFK_CLIENT, ds.getFlags() & ~F_B3_HDR);
    }

    @Test
    public void testOutputZipkinSingleB3Header() {
        Map<String, Object> rec = outputOf(DFM_ZIPKIN | F_B3_HDR, F_SAMPLE);
        DTraceContext ds = (DTraceContext) rec.get(DTRACE);

        assertEquals("0af7651916cd43dd8448eb211c80319c-" + String.format("%016x", ds.getSpanId()) + "-1-2222222222222222",
                rec.get("b3"));
        assertNull(rec.get("x-b3-traceid"));
    }

    @Test
    public void testOutputJaegerHeaderWithBaggage() {
        DTraceContext parent = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0, 0x2222222222222222L, 1L,
                DJM_JAEGER | F_SAMPLE);
        parent.getBaggage().put("user", "bob");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(DTRACE, parent);
        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        tracer.dtraceOutput(0, DFK_CLIENT).process(rec);
        DTraceContext ds = (DTraceContext) rec.get(DTRACE);

        assertEquals("0af7651916cd43dd8448eb211c80319c:" + String.format("%016x", ds.getSpanId()) + ":"
                + "2222222222222222" + ":" + String.format("%02x", (ds.getFlags() & 0xff)), rec.get("uber-trace-id"));
        assertEquals("bob", rec.get("uberctx-user"));
    }

    @Test
    public void testOutputJaegerParentWithTopBitSetIsHex() {
        // 0xb7ad6b7169203331 is negative as a signed long: its decimal form is not 16 hex digits
        DTraceContext parent = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0, 0xb7ad6b7169203331L, 1L,
                DJM_JAEGER | F_SAMPLE);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(DTRACE, parent);
        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        tracer.dtraceOutput(0, DFK_CLIENT).process(rec);

        String[] fields = ((String) rec.get(DH_UBER_TID)).split(":");
        assertEquals("b7ad6b7169203331", fields[2]);
    }

    @Test
    public void testOutputW3cTraceparentAndTracestate() {
        DTraceContext parent = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0, 0x2222222222222222L, 1L,
                DFM_W3C | F_SAMPLE);
        parent.setTraceState("vendor=x");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(DTRACE, parent);
        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP_CLI"), 42L, 0);
        tracer.dtraceOutput(0, DFK_CLIENT).process(rec);
        DTraceContext ds = (DTraceContext) rec.get(DTRACE);

        assertEquals("00-0af7651916cd43dd8448eb211c80319c-" + String.format("%016x", ds.getSpanId()) + "-"
                + String.format("%02x", ds.getFlags() & 0xff), rec.get("traceparent"));
        assertEquals("vendor=x", rec.get("tracestate"));
    }

    // Inbound parsing per format

    private DTraceContext inputOf(String name, String value) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(name, value);
        LTraceHandler th = ((LTracer) (agentInstance.getTracer())).getLtHandler();
        th.traceEnter(42, 42L);
        th.traceBegin(sid("HTTP"), 24L, 0);
        tracer.dtraceInput(DFM_W3C, DFK_SERVER).process(rec);
        return th.getDTraceState();
    }

    @Test
    public void testInputZipkinSingleB3() {
        DTraceContext ds = inputOf("b3", "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-1");
        assertEquals("0af7651916cd43dd8448eb211c80319c", ds.getTraceIdHex());
        assertTrue(ds.hasFlags(F_SAMPLE | F_B3_HDR));
    }

    @Test
    public void testInputW3cTraceparent() {
        DTraceContext ds = inputOf("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        assertEquals("0af7651916cd43dd8448eb211c80319c", ds.getTraceIdHex());
        assertTrue(ds.hasFlags(F_SAMPLE));
        assertEquals("the header span id is the parent", "b7ad6b7169203331", ds.getParentIdHex());
        assertNotEquals("b7ad6b7169203331", ds.getSpanIdHex());
    }

    @Test
    public void testInputUpperCaseHexIsAccepted() {
        DTraceContext ds = inputOf("traceparent", "00-0AF7651916CD43DD8448EB211C80319C-B7AD6B7169203331-01");
        assertEquals("0af7651916cd43dd8448eb211c80319c", ds.getTraceIdHex());
    }

    @Test
    public void testInputNonHexLettersAreAnUnparseableHeaderNotAnException() {
        // 'g' is not a hex digit: the header is skipped (a new context is started) instead of throwing
        DTraceContext ds = inputOf("traceparent", "00-0af7651916cd43dd8448eb211c80319g-b7ad6b7169203331-01");
        assertNotNull(ds);
        assertNotEquals("0af7651916cd43dd8448eb211c80319g", ds.getTraceIdHex());
    }

    @Test
    public void testProcHeaderLowerCasesIndependentOfDefaultLocale() {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            Map<String, Object> rec = new HashMap<String, Object>();

            tracer.procHeader(rec, "X-B3-TraceId", 1, "abc", "H.");

            assertEquals("abc", rec.get("x-b3-traceid"));
        } finally {
            Locale.setDefault(saved);
        }
    }

}
