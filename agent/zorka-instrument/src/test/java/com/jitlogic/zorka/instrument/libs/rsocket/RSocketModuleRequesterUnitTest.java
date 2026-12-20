package com.jitlogic.zorka.instrument.libs.rsocket;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Requester Probes of {@code libs/rsocket} on instrumented requests through the fakes (AC 1a, 1c client side). */
public class RSocketModuleRequesterUnitTest extends RSocketTestBase {

    private static final String CALLS = "rpc.client.calls[rsocket,,echo]";
    private static final String ERRORS = "rpc.client.errors[rsocket,,echo]";
    private static final String ZIPKIN = "message/x.rsocket.tracing-zipkin.v0";

    private TraceRecord onlySpan(String interaction) {
        TraceRecord span = onlyRpcSpan();
        assertEquals("rpc", name(span.getMarker().getTraceId()));
        assertEquals("rsocket", attr(span, "rpc.system"));
        assertEquals(interaction, attr(span, "rpc.rsocket.interaction"));
        assertEquals("CLIENT", attr(span, "span.kind"));
        return span;
    }

    /** The request's metadata holds one Zipkin entry, with the Span's own trace and span id. */
    private void carriesItsOwnContext(Map<String, Object> r, TraceRecord span) {
        List<byte[]> z = entries(sentMetadata(r), 0x7D);
        assertEquals(1, z.size());
        assertArrayEquals(new String[]{ctx(span).getTraceIdHex(), ctx(span).getSpanIdHex()}, zipkinIds(z.get(0)));
    }

    @Test
    public void aSpringRequestResponseIsOneSpanThatSendsItsOwnIdsInAZipkinEntry() {
        Map<String, Object> r = request("rr", "echo", "hello", null, "spring", "payload");

        assertEquals(Arrays.asList("next echo hello", "complete"), r.get("signals"));
        TraceRecord span = onlySpan("request_response");
        assertEquals("echo", attr(span, "rpc.method"));
        assertFalse(isError(span));
        assertEquals(0L, ctx(span).getParentId());
        carriesItsOwnContext(r, span);
        assertEquals(1, entries(sentMetadata(r), 0x7E).size());
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void aTracingEntryTheApplicationAddedIsKeptAloneAndBecomesALink() {
        byte[] preset = zipkinEntry(T, S);
        Map<String, Object> r = request("rr", "echo", "hello", Collections.<String, Object>singletonMap(ZIPKIN, preset),
            "spring", "payload");

        List<byte[]> z = entries(sentMetadata(r), 0x7D);
        assertEquals(1, z.size());
        assertArrayEquals(preset, z.get(0));
        TraceRecord span = onlySpan("request_response");
        assertEquals(T + "-" + S, attr(span, "zorka.links"));
    }

    @Test
    public void anErrorFrameIsAnErrorWithItsClassAndALateCancelChangesNothing() {
        Map<String, Object> r = request("rr", "echo", "hello", null, "spring", "error");

        assertEquals(Collections.singletonList("error ApplicationErrorException"), r.get("signals"));
        TraceRecord span = onlySpan("request_response");
        assertTrue(isError(span));
        assertEquals("io.rsocket.exceptions.ApplicationErrorException", attr(span, "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aCancelEndsTheSpanWithoutError() {
        request("rr", "echo", "hello", null, "spring", "cancel");

        TraceRecord span = onlySpan("request_response");
        assertFalse(isError(span));
        assertNull(attr(span, "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void aStreamIsOneSpanEndedByItsComplete() {
        Map<String, Object> r = request("stream", "echo", "2", null, "spring", "complete");

        assertEquals(Arrays.asList("next item 0", "next item 1", "complete"), r.get("signals"));
        carriesItsOwnContext(r, onlySpan("request_stream"));
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void aFireAndForgetIsOneSpanEndedWhenItIsSent() {
        Map<String, Object> r = request("fnf", "echo", "hello", null, "spring", "none");

        assertEquals(Collections.singletonList("complete"), r.get("signals"));
        carriesItsOwnContext(r, onlySpan("fire_and_forget"));
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void anExceptionOutOfAFireAndForgetSubscribeIsAnError() {
        Map<String, Object> r = request("fnf", "echo", "hello", null, "throwing", "none");

        assertEquals("subscriber failed", r.get("thrown"));
        TraceRecord span = onlySpan("fire_and_forget");
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aRequesterSubscribedOnTheConnectingThreadKeepsTheSpanItsMetadataNames() {
        Map<String, Object> r = request("rr", "echo", "hello", null, "connecting", "payload");

        TraceRecord span = onlySpan("request_response");
        carriesItsOwnContext(r, span);
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void aRequestWithoutSpringIsASpanWithItsRouteAndWritesNothing() {
        Map<String, Object> r = request("rr", "echo", "hello", null, "plain", "payload");

        TraceRecord span = onlySpan("request_response");
        assertEquals("echo", attr(span, "rpc.method"));
        assertEquals(0, entries(sentMetadata(r), 0x7D).size());
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void resolvedAsyncMetadataGetsASpanButNoEntry() {
        Map<String, Object> r = request("rr", "echo", "hello", null, "async", "payload");

        onlySpan("request_response");
        assertEquals(0, entries(sentMetadata(r), 0x7D).size());
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void aNonCompositeEncoderIsLeftAloneAndTheRequestStillGetsASpan() {
        Map<String, Object> r = request("rr", "echo", "hello", null, "noncomposite", "payload");

        TraceRecord span = onlySpan("request_response");
        assertNull(attr(span, "rpc.method"));
        assertEquals(Arrays.asList("next echo hello", "complete"), r.get("signals"));
    }

    @Test
    public void inEveryPropagationModeTheContextGoesOutAsAZipkinEntry() {
        for (String mode : new String[]{"w3c", "jaeger"}) {
            propagation = mode;
            stopAgent();
            out.clear();
            startAgent();
            Map<String, Object> r = request("rr", "echo", "hello", null, "spring", "payload");
            carriesItsOwnContext(r, onlySpan("request_response"));
        }
    }

    @Test
    public void requestsOnAThreadInNoSpanAreRootSpansAndCountOncePerRequest() {
        for (int i = 0; i < 3; i++) {
            request("rr", "echo", "hello", null, "spring", "payload");
        }
        assertEquals(3, rpcSpans().size());
        assertEquals(3L, zabbix(CALLS));
    }

    /** A request that fails before its frame goes out is one Span, ended as an error with the given type. */
    private void failsBeforeSending(String outcome, String signal, String errorType) {
        String[][] cases = {{"rr", "request_response"}, {"stream", "request_stream"}, {"fnf", "fire_and_forget"}};
        for (String[] c : cases) {
            out.clear();
            Map<String, Object> r = request(c[0], "echo", "hello", null, "spring", outcome);

            String what = outcome + " " + c[0];
            assertEquals(what, Collections.singletonList("error " + signal), r.get("signals"));
            assertEquals(what, Collections.emptyList(), r.get("frames"));
            TraceRecord span = onlySpan(c[1]);
            assertTrue(what, isError(span));
            assertEquals(what, errorType, attr(span, "error.type"));
        }
        assertEquals(3L, zabbix(CALLS));
        assertEquals(3L, zabbix(ERRORS));
    }

    @Test
    public void aRequestOnAClosedConnectionIsAnErrorOfTheConnectionsTerminationError() {
        failsBeforeSending("closed", "ClosedChannelException", "java.nio.channels.ClosedChannelException");
    }

    @Test
    public void aRejectedPayloadIsAnErrorOfAnUnknownType() {
        failsBeforeSending("rejected", "IllegalArgumentException", "_OTHER");
    }

    @Test
    public void aFailedSendIsAnErrorOfTheSendsException() {
        failsBeforeSending("sendfail", "IllegalStateException", "java.lang.IllegalStateException");
    }

    @Test
    public void metadataThatFailsToEncodeEndsTheSpanAsAnError() {
        Map<String, Object> r = request("rr", "echo", "hello",
            Collections.<String, Object>singletonMap("text/plain", new IllegalArgumentException("no encoder")),
            "spring", "none");

        assertEquals("no encoder", r.get("thrown"));
        assertEquals(Collections.emptyList(), r.get("frames"));
        TraceRecord span = onlyRpcSpan();
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalArgumentException", attr(span, "error.type"));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));

        // the next request on the thread is a Span of its own
        request("rr", "echo", "hello", null, "spring", "payload");
        assertEquals(2, rpcSpans().size());
        assertFalse(isError(rpcSpans().get(1)));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void anEncoderEncodedTwiceSendsTheIdsOfEachAttemptWithoutALink() {
        Map<String, Object> r = run("retried", "echo", "hello");

        assertEquals(Arrays.asList(Collections.singletonList("error ApplicationErrorException"),
            Arrays.asList("next echo hello", "complete")), r.get("signals"));
        List<TraceRecord> spans = rpcSpans();
        assertEquals(describe(spans), 2, spans.size());
        List<byte[]> md = (List<byte[]>) r.get("metadata");
        for (int i = 0; i < 2; i++) {
            TraceRecord span = spans.get(i);
            List<byte[]> z = entries(md.get(i), 0x7D);
            assertEquals("attempt " + i, 1, z.size());
            assertArrayEquals(new String[]{ctx(span).getTraceIdHex(), ctx(span).getSpanIdHex()}, zipkinIds(z.get(0)));
            assertNull(attr(span, "zorka.links"));
            assertEquals(0L, ctx(span).getParentId());
        }
        assertTrue(isError(spans.get(0)));
        assertFalse(isError(spans.get(1)));
        assertEquals(2L, zabbix(CALLS));
        assertEquals(1L, zabbix(ERRORS));
    }

    /** A Spring request through rsocket-core's client whose first attempt ends before the connection, then a retry. */
    @SuppressWarnings("unchecked")
    private List<TraceRecord> retriedThroughClient(String first, List<String> firstSignals) {
        Map<String, Object> r = run("retriedThroughClient", "echo", "hello", first);

        assertEquals(Arrays.asList(firstSignals, Arrays.asList("next echo hello", "complete")), r.get("signals"));
        assertEquals("both requests' payloads released", Arrays.asList(0, 0),
            ((List<Object>) r.get("refCounts")).subList(0, 2));
        List<TraceRecord> spans = rpcSpans();
        assertEquals(describe(spans), 2, spans.size());
        List<byte[]> md = (List<byte[]>) r.get("metadata");
        assertEquals(1, md.size());
        carriesItsOwnContext(r, spans.get(1));
        assertFalse(ctx(spans.get(0)).getSpanIdHex().equals(ctx(spans.get(1)).getSpanIdHex()));
        for (TraceRecord span : spans) {
            assertNull(attr(span, "zorka.links"));
            assertEquals("echo", attr(span, "rpc.method"));
        }
        assertFalse(isError(spans.get(1)));
        assertEquals(2L, zabbix(CALLS));
        return spans;
    }

    @Test
    public void aRequestWhoseConnectionFailsIsAnErrorAndItsRetryAFreshSpan() {
        List<TraceRecord> spans = retriedThroughClient("refused", Collections.singletonList("error ConnectException"));

        assertTrue(isError(spans.get(0)));
        assertEquals("java.net.ConnectException", attr(spans.get(0), "error.type"));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aRequestCancelledWhileConnectingEndsWithoutErrorAndItsRetryIsAFreshSpan() {
        List<TraceRecord> spans = retriedThroughClient("cancel", Collections.<String>emptyList());

        assertFalse(isError(spans.get(0)));
        assertEquals(0L, zabbix(ERRORS));
    }

    @Test
    public void aBlockedFireAndForgetWithoutSpringIsOneSpanEndedWhenItIsSent() {
        Map<String, Object> r = request("fnf", "echo", "hello", null, "blocking", "none");

        assertEquals(Collections.singletonList("returned"), r.get("signals"));
        assertEquals(1, ((List<?>) r.get("frames")).size());
        TraceRecord span = onlySpan("fire_and_forget");
        assertEquals("echo", attr(span, "rpc.method"));
        assertFalse(isError(span));
        assertEquals(1L, zabbix(CALLS));
    }

    @Test
    public void aBlockedFireAndForgetOnAClosedConnectionIsAnErrorOfTheThrownException() {
        Map<String, Object> r = request("fnf", "echo", "hello", null, "blocking", "closed");

        assertEquals(Collections.emptyList(), r.get("frames"));
        TraceRecord span = onlySpan("fire_and_forget");
        assertTrue(isError(span));
        assertEquals(1L, zabbix(ERRORS));
    }

    @Test
    public void aSecondSubscriberAfterTheFirstRequestEndedIsAnErrorSpan() {
        Map<String, Object> r = run("resubscribed", "echo", "hello", "after");

        assertEquals(Arrays.asList(Arrays.asList("next echo hello", "complete"),
            Collections.singletonList("error IllegalStateException")), r.get("signals"));
        List<TraceRecord> spans = rpcSpans();
        assertEquals(describe(spans), 2, spans.size());
        assertFalse(isError(spans.get(0)));
        assertTrue(isError(spans.get(1)));
        assertEquals("_OTHER", attr(spans.get(1), "error.type"));
        // the first request released the payload: the second Span has no route
        assertNull(attr(spans.get(1), "rpc.method"));
    }

    @Test
    public void aSecondSubscriberWhileTheFirstRequestRunsLeavesItsSpanAlone() {
        Map<String, Object> r = run("resubscribed", "echo", "hello", "during");

        assertEquals(Arrays.asList(Arrays.asList("next echo hello", "complete"),
            Collections.singletonList("error IllegalStateException")), r.get("signals"));
        assertFalse(isError(onlySpan("request_response")));
        assertEquals(1L, zabbix(CALLS));
        assertEquals(0L, zabbix(ERRORS));
    }
}
