package com.jitlogic.zorka.instrument.libs.webflux;

import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.http.HttpTestAccess;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * WebFlux streams ({@code WEBFLUX_STREAM_*}) on the codec fakes: a streaming writer's {@code write} attaches the
 * stream state to the open Reactor Netty request of its response, SSE counts {@code encodeEvent} calls (bytes: the
 * {@code CharSequence} data and the encoded data buffers, no framing), other streaming bodies count the per-element
 * encodes; the request's terminal callback gives the close reason and records the stream metric only.
 */
public class WebFluxStreamUnitTest extends WebFluxTestBase {

    private static final String APP_STREAM = "com.example.webflux.StreamScenarios";
    private static final List<String> FIVE = Arrays.asList("a", "bb", "ccc", "d\u00e9", "e");
    private static final long FIVE_BYTES = 1 + 2 + 3 + 3 + 1;

    @SuppressWarnings("unchecked")
    private Map<String, Object> stream(Object... kv) {
        return (Map<String, Object>) app.call(APP_STREAM, "stream", spec(kv));
    }

    private Map<String, Object> span() {
        return attrs(onlyServerSpan());
    }

    private long streams(String labels) {
        return ((Number) f.zabbix("http.server.stream.calls[" + labels + "]")).longValue();
    }

    @Test
    public void sseWriteAttachesAndCountsEachEventWithItsStringData() {
        start();
        stream("writer", "sse", "items", FIVE);

        Map<String, Object> a = span();
        assertEquals(Boolean.TRUE, a.get("http.response.streaming"));
        assertEquals(5L, a.get("http.response.stream.events"));
        assertEquals(FIVE_BYTES, a.get("http.response.stream.size"));
        assertEquals("complete", a.get("http.response.stream.close"));
        assertEquals(1L, streams("GET,(unmatched),complete"));
        assertEquals(0L, calls(""));
        assertEquals(0.0, active(), 0.0);
        assertEquals("an ended WebFlux stream request does not linger (no container redispatches it)", 0,
            HttpTestAccess.registrySize(f.module(HttpModule.class)));
    }

    @Test
    public void sseObjectDataCountsTheEncodedDataBuffersOnce() {
        start();
        stream("writer", "sse", "items", Arrays.asList(1, 22, 333, 4, 5));

        Map<String, Object> a = span();
        assertEquals(5L, a.get("http.response.stream.events"));
        // the encoder's "JSON" is the quoted text: 3 + 4 + 5 + 3 + 3
        assertEquals(18L, a.get("http.response.stream.size"));
    }

    @Test
    public void jsonWriteIsNoStream() {
        start();
        stream("writer", "encoder", "encoder", "jackson2", "contentType", "application/json", "items", FIVE);

        Map<String, Object> a = span();
        assertNull(a.get("http.response.streaming"));
        assertNull(a.get("http.response.stream.events"));
        assertEquals(1L, calls(""));
        assertEquals(0L, streams(""));
    }

    @Test
    public void ndjsonCountsEachElementEncodeOfEveryEncoder() {
        start();
        String[] encoders = {"jackson2", "jackson3", "chars"};
        // the Jackson fakes: each element quoted, then the "\n" separator; the CharSequence encoder: the text
        long[] bytes = {FIVE_BYTES + 5 * 3, FIVE_BYTES + 5 * 3, FIVE_BYTES};
        for (int i = 0; i < encoders.length; i++) {
            String enc = encoders[i];
            out.clear();
            stream("writer", "encoder", "encoder", enc, "contentType", "application/x-ndjson", "items", FIVE);
            Map<String, Object> a = span();
            assertEquals(enc, Boolean.TRUE, a.get("http.response.streaming"));
            assertEquals(enc, 5L, a.get("http.response.stream.events"));
            assertEquals(enc, bytes[i], a.get("http.response.stream.size"));
        }
        assertEquals(3L, streams(",,complete"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void mergeOfHintsThatAreNoStreamKeyMapsNothing() {
        start();
        java.util.Map<String, Object> plain = new java.util.HashMap<String, Object>();
        plain.put("logPrefix", "[x] ");
        Map<String, Object> merged = (Map<String, Object>) app.call(APP_STREAM, "mergeHints", spec("hints", plain));

        assertEquals("v", merged.get("k"));
        HttpModule http = f.module(HttpModule.class);
        assertNull(http.stream(merged));
        assertNull(http.stream(plain));
    }

    @Test
    public void streamJsonAndEventStreamContentTypesAttachToo() {
        start();
        stream("writer", "encoder", "encoder", "jackson2", "contentType", "application/stream+json", "items", FIVE);
        assertEquals(5L, span().get("http.response.stream.events"));
        out.clear();
        stream("writer", "encoder", "encoder", "chars", "contentType", "text/event-stream", "items", FIVE);
        assertEquals(Boolean.TRUE, span().get("http.response.streaming"));
    }

    @Test
    public void decoratedResponseReachesTheRequestOfItsNativeResponse() {
        start();
        Map<String, Object> r = stream("writer", "sse", "decorate", true, "items", FIVE);

        assertSame(r.get("nativeRequest"), r.get("nativeResponse"));
        assertEquals(5L, span().get("http.response.stream.events"));
    }

    @Test
    public void terminalCallbackGivesTheCloseReason() {
        start();
        stream("writer", "sse", "items", FIVE, "end", "dispose");
        assertEquals("disconnect", span().get("http.response.stream.close"));
        out.clear();
        stream("writer", "sse", "items", FIVE, "end", "close");
        assertEquals("disconnect", span().get("http.response.stream.close"));
        out.clear();
        stream("writer", "sse", "items", FIVE, "end", "error");
        assertEquals("error", span().get("http.response.stream.close"));

        assertEquals(0, HttpTestAccess.registrySize(f.module(HttpModule.class)));
        assertEquals(2L, streams(",,disconnect"));
        assertEquals(1L, streams(",,error"));
        assertEquals(0L, calls(""));
    }

    @Test
    public void clientMessageRecordsNothing() {
        start();
        app.call(APP_STREAM, "clientWrite", spec("encoder", "jackson2", "items", FIVE));

        assertTrue(describe(out), serverSpans().isEmpty());
        assertEquals(0L, streams(""));
    }
}
