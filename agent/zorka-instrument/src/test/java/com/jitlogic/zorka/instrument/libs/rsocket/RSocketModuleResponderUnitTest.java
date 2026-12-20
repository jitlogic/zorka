package com.jitlogic.zorka.instrument.libs.rsocket;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Responder Probes of {@code libs/rsocket} on instrumented dispatches through the fakes (AC 1b, 1c server side). */
public class RSocketModuleResponderUnitTest extends RSocketTestBase {

    private static final String CALLS = "rpc.server.calls[rsocket,,echo]";
    private static final String ERRORS = "rpc.server.errors[rsocket,,echo]";

    private TraceRecord onlySpan(String interaction) {
        TraceRecord span = onlyRpcSpan();
        assertEquals("rpc", name(span.getMarker().getTraceId()));
        assertEquals("rsocket", attr(span, "rpc.system"));
        assertEquals(interaction, attr(span, "rpc.rsocket.interaction"));
        assertEquals("SERVER", attr(span, "span.kind"));
        return span;
    }

    /** The Span continues trace {@link #T} with parent {@link #S}, and has one resumed child that ran the handler. */
    private void continuesAndResumes(TraceRecord span) {
        assertEquals(T, ctx(span).getTraceIdHex());
        assertEquals(S, String.format("%016x", ctx(span).getParentId()));
        assertNotEquals(S, ctx(span).getSpanIdHex());
        List<TraceRecord> children = childrenOf(span);
        assertEquals(describe(children), 1, children.size());
        assertEquals(T, ctx(children.get(0)).getTraceIdHex());
        assertTrue(describe(children), callTreeHas(children.get(0), "echo"));
    }

    @Test
    public void aRequestResponseWithAZipkinEntryContinuesItsContext() {
        Map<String, Object> r = respond("rr", zipkinMetadata("echo", T, S, P), "hi", "none", false);

        assertEquals(Collections.singletonList("NEXT_COMPLETE 1 echo hi"), r.get("frames"));
        TraceRecord span = onlySpan("request_response");
        assertEquals("echo", attr(span, "rpc.method"));
        assertFalse(isError(span));
        continuesAndResumes(span);
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void aTraceparentNamedEntryIsAContextToo() {
        byte[] md = composite("echo", Collections.singletonMap("traceparent",
            ("00-" + T + "-" + S + "-01").getBytes(StandardCharsets.US_ASCII)));
        respond("rr", md, "hi", "none", false);

        continuesAndResumes(onlySpan("request_response"));
    }

    @Test
    public void aFailingHandlerIsAnErrorEndedOnce() {
        Map<String, Object> r = respond("rr", zipkinMetadata("echo", T, S, null), "fail", "cancel", false);

        assertEquals(Collections.singletonList("ERROR 1"), r.get("frames"));
        TraceRecord span = onlySpan("request_response");
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalArgumentException", attr(span, "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aCancelledStreamEndsOnceWithoutError() {
        Map<String, Object> r = respond("stream", zipkinMetadata("echo", T, S, null), "ticks", "cancel", false);

        assertEquals(Collections.singletonList("ticks"), r.get("cancelled"));
        TraceRecord span = onlySpan("request_stream");
        assertFalse(isError(span));
        continuesAndResumes(span);
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void aStreamEndsAtItsComplete() {
        Map<String, Object> r = respond("stream", zipkinMetadata("echo", T, S, null), "3", "none", false);

        assertEquals(4, ((List<?>) r.get("frames")).size());
        onlySpan("request_stream");
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void aFireAndForgetIsOneSpanForItsDispatch() {
        for (boolean interceptor : new boolean[]{false, true}) {
            out.clear();
            Map<String, Object> r = respond("fnf", zipkinMetadata("echo", T, S, null), "log", "none", interceptor);
            assertEquals(Collections.singletonList("log"), r.get("handled"));
            TraceRecord span = onlySpan("fire_and_forget");
            assertFalse(isError(span));
            continuesAndResumes(span);
        }
        assertEquals(2L, zabbix(CALLS));
    }

    @Test
    public void aFailingFireAndForgetHandlerIsAnError() {
        respond("fnf", zipkinMetadata("echo", T, S, null), "fail", "none", false);

        TraceRecord span = onlySpan("fire_and_forget");
        assertTrue(isError(span));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aFragmentedFirstFrameGetsNoSpan() {
        for (String i : new String[]{"rr", "fnf"}) {
            Map<String, Object> r = respond(i, zipkinMetadata("echo", T, S, null), "hi", "fragmented", false);
            assertEquals(Collections.singletonList("hi"), r.get("handled"));
        }
        assertEquals(describe(out), 0, rpcSpans().size());
        respond("rr", zipkinMetadata("echo", T, S, null), "hi", "none", false);
        assertEquals(1, rpcSpans().size());
    }

    @Test
    public void aPayloadWhoseMetadataCannotBeReadStartsANewTraceWithoutRoute() {
        Map<String, Object> r = respond("rr", null, "hi", "broken", false);

        assertEquals(Collections.singletonList("NEXT_COMPLETE 1 echo hi"), r.get("frames"));
        TraceRecord span = onlySpan("request_response");
        assertNull(attr(span, "rpc.method"));
        assertNotEquals(T, ctx(span).getTraceIdHex());
        assertEquals(0L, ctx(span).getParentId());
    }

    @Test
    public void payloadReferenceCountsAreThoseOfTheApplication() {
        Map<String, Object> r = respond("rr", zipkinMetadata("echo", T, S, null), "hi", "none", false);
        assertEquals(Arrays.asList(0, 0), r.get("refCounts"));
    }
}
