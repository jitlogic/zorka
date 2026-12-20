package com.jitlogic.zorka.instrument.libs.grpc;

import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Server Probes of {@code libs/grpc} on real instrumented calls through the fakes (AC 1, server half). */
public class GrpcModuleServerUnitTest extends GrpcTestBase {

    private static final String CALLS = "rpc.server.calls[grpc,zorka.e2e.Echo,Say]";
    private static final String ERRORS = "rpc.server.errors[grpc,zorka.e2e.Echo,Say]";

    @Test
    public void aCallThroughTwoInterceptorsIsOneSpanContinuingTheTraceparentWithAResumedServiceMethod() {
        Map<String, Object> r = run("serverUnary", "OK",
            Collections.singletonMap("traceparent", "00-" + T + "-" + S + "-01"));

        assertEquals("OK", r.get("code"));
        TraceRecord span = onlyRpcSpan();
        assertEquals("rpc", name(span.getMarker().getTraceId()));
        assertEquals("grpc", attr(span, "rpc.system"));
        assertEquals(SERVICE, attr(span, "rpc.service"));
        assertEquals(METHOD, attr(span, "rpc.method"));
        assertEquals(0, attr(span, "rpc.grpc.status_code"));
        assertEquals("SERVER", attr(span, "span.kind"));
        assertFalse(isError(span));
        assertEquals(T, ctx(span).getTraceIdHex());
        assertEquals(S, ctx(span).getParentIdHex());
        assertNotEquals(S, ctx(span).getSpanIdHex());

        List<TraceRecord> children = childrenOf(span);
        int withService = 0;
        for (TraceRecord c : children) {
            assertEquals(T, ctx(c).getTraceIdHex());
            if (callTreeHas(c, "say")) {
                withService++;
            }
        }
        assertEquals(describe(children), 1, withService);

        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void notFoundIsCodeFiveWithoutAnError() {
        run("serverUnary", "NOT_FOUND", null);

        TraceRecord span = onlyRpcSpan();
        assertEquals(5, attr(span, "rpc.grpc.status_code"));
        assertFalse(isError(span));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void internalIsAnErrorWithItsCodeNameAsErrorType() {
        run("serverUnary", "INTERNAL", null);

        TraceRecord span = onlyRpcSpan();
        assertEquals(13, attr(span, "rpc.grpc.status_code"));
        assertTrue(isError(span));
        assertEquals("INTERNAL", attr(span, "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aCancelledCallThatCompletesLaterEndsOnceWithCodeOneFromClosed() {
        Map<String, Object> r = run("serverCancelled", false);

        assertEquals("OK", r.get("code"));
        TraceRecord span = onlyRpcSpan();
        assertEquals(1, attr(span, "rpc.grpc.status_code"));
        assertFalse(isError(span));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void aCancelAfterTheDeadlineExpiredIsDeadlineExceededAndAnError() {
        run("serverCancelled", true);

        TraceRecord span = onlyRpcSpan();
        assertEquals(4, attr(span, "rpc.grpc.status_code"));
        assertTrue(isError(span));
        assertEquals("DEADLINE_EXCEEDED", attr(span, "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void anExceptionOutOfStartCallEndsTheSpanWithItAndReachesTheCaller() {
        IllegalStateException boom = new IllegalStateException("boom");
        try {
            app.call(GrpcFixture.APP, "serverStartThrows", boom);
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
}
