package com.jitlogic.zorka.instrument.libs.grpc;

import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Client Probes of {@code libs/grpc} on real instrumented calls through the fakes (AC 1, client half). */
public class GrpcModuleClientUnitTest extends GrpcTestBase {

    private static final String CALLS = "rpc.client.calls[grpc,zorka.e2e.Echo,Say]";
    private static final String ERRORS = "rpc.client.errors[grpc,zorka.e2e.Echo,Say]";

    @SuppressWarnings("unchecked")
    private static List<String> header(Map<String, Object> r, String name) {
        return ((Map<String, List<String>>) r.get("headers")).get(name);
    }

    @Test
    public void aCallThroughTwoForwardingCallsIsOneSpanThatInjectsItsOwnContext() {
        Map<String, Object> r = run("clientUnary", "OK", null, new String[0]);

        assertEquals("OK", r.get("code"));
        TraceRecord span = onlyRpcSpan();
        assertEquals("rpc", name(span.getMarker().getTraceId()));
        assertEquals("grpc", attr(span, "rpc.system"));
        assertEquals(SERVICE, attr(span, "rpc.service"));
        assertEquals(METHOD, attr(span, "rpc.method"));
        assertEquals(0, attr(span, "rpc.grpc.status_code"));
        assertEquals("CLIENT", attr(span, "span.kind"));
        assertFalse(isError(span));
        assertEquals(Collections.singletonList("00-" + ctx(span).getTraceIdHex() + "-" + ctx(span).getSpanIdHex()
            + "-01"), header(r, "traceparent"));

        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void aTraceparentTheApplicationSetBeforeIsKeptAndBecomesALink() {
        String preset = "00-" + T + "-" + S + "-01";
        Map<String, Object> r = run("clientUnary", "OK", Collections.singletonMap("traceparent", preset),
            new String[0]);

        assertEquals(Collections.singletonList(preset), header(r, "traceparent"));
        TraceRecord span = onlyRpcSpan();
        assertEquals(T + "-" + S, attr(span, "zorka.links"));
    }

    @Test
    public void anInterceptorThatPutsItsOwnTraceparentLaterAddsASecondValue() {
        Map<String, Object> r = run("clientUnary", "OK", null, new String[]{"traceparent", "00-" + T + "-" + S + "-01"});

        TraceRecord span = onlyRpcSpan();
        assertEquals(Arrays.asList("00-" + ctx(span).getTraceIdHex() + "-" + ctx(span).getSpanIdHex() + "-01",
            "00-" + T + "-" + S + "-01"), header(r, "traceparent"));
    }

    @Test
    public void everyNonOkCodeIsAnErrorWithItsCodeName() {
        run("clientUnary", "NOT_FOUND", null, new String[0]);

        TraceRecord span = onlyRpcSpan();
        assertEquals(5, attr(span, "rpc.grpc.status_code"));
        assertTrue(isError(span));
        assertEquals("NOT_FOUND", attr(span, "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aDelayedCallStartingTheRealCallOnAnotherThreadIsStillOneSpanCountedOnce() {
        Map<String, Object> r = run("clientDelayed");

        assertEquals("OK", r.get("code"));
        TraceRecord span = onlyRpcSpan();
        assertEquals(SERVICE, attr(span, "rpc.service"));
        assertEquals(METHOD, attr(span, "rpc.method"));
        assertEquals(1, header(r, "traceparent").size());
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void anExceptionOutOfStartEndsTheSpanWithItAndReachesTheCaller() {
        IllegalStateException boom = new IllegalStateException("boom");
        try {
            app.call(GrpcFixture.APP, "clientStartThrows", boom);
            fail("exception expected");
        } catch (IllegalStateException e) {
            assertSame(boom, e);
        }

        TraceRecord span = onlyRpcSpan();
        assertTrue(isError(span));
        assertEquals("boom", ((SymbolicException) span.getException()).getMessage());
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aClientCallOnAThreadInNoSpanIsARootSpan() {
        run("clientUnary", "OK", null, new String[0]);
        assertEquals(0L, ctx(onlyRpcSpan()).getParentId());
    }
}
