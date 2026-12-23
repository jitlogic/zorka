package com.jitlogic.zorka.instrument.http;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * {@code http/spring-codec} on WebFlux and WebClient: per-value codec calls reach the server or client Span of the
 * HTTP message their hints lead to, with running totals per message and one metric observation per call.
 */
public class SpringCodecModuleReactiveUnitTest extends CodecTestBase {

    private static final String REQ = "http.server.request.body.codec.calls[]";
    private static final String REQ_ERRORS = "http.server.request.body.codec.errors[]";
    private static final String RESP = "http.server.response.body.codec.calls[]";
    private static final String CLIENT = "http.client.request.body.codec.calls[]";
    /** The fake encoders' output for {@code "a"}: the quoted text. */
    private static final long ONE = 3L;

    private static final String[] PROBES = {"CODEC_WRITE", "CODEC_READ", "CODEC_DECODE_RELAY", "CODEC_HINTS",
        "CODEC_DECODE_VALUE", "CODEC_ENCODE_VALUE", "CODEC_ENCODE_VALUE_J3"};

    private Object scenario(String method, Object... args) {
        return call("ReactiveScenarios", method, args);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(String method, Object... args) {
        return (Map<String, Object>) scenario(method, args);
    }

    private Object encode(Map<String, Object> flow, String encoder, boolean context, Object body) {
        return scenario("run", scenario("write", flow.get("response"), encoder, context,
            "application/json;charset=UTF-8", body, map("hints")));
    }

    private Object decode(Map<String, Object> flow, boolean context, String body) {
        return scenario("run", scenario("readMono", flow, context, body, map("hints")));
    }

    private static void assertDuration(Object v) {
        assertTrue(String.valueOf(v), v instanceof Double && (Double) v > 0);
    }

    private void assertNoBody(Map<String, Object> attrs) {
        for (String name : attrs.keySet()) {
            assertFalse(name, name.startsWith("http.request.body.") || name.startsWith("http.response.body."));
        }
    }

    private void assertNoMetrics() {
        assertEquals(0L, zabbix(REQ));
        assertEquals(0L, zabbix(RESP));
        assertEquals(0L, zabbix(CLIENT));
    }

    private void encodedResponse(String encoder, boolean context) {
        start();
        Map<String, Object> flow = map("server");
        encode(flow, encoder, context, "a");
        scenario("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertEquals("application/json", attrs.get("http.response.body.media_type"));
        assertEquals(ONE, attrs.get("http.response.body.size"));
        assertDuration(attrs.get("http.response.body.codec_duration"));
        assertFalse(attrs.containsKey("http.request.body.media_type"));
        assertEquals(1L, zabbix(RESP));
        assertEquals(0L, zabbix(REQ));
        assertEquals(0L, zabbix(CLIENT));
    }

    @Test
    public void aJackson2ResponseBodyReachesTheServerSpan() {
        encodedResponse("j2", false);
    }

    @Test
    public void aJackson3ResponseBodyReachesTheServerSpan() {
        encodedResponse("j3", false);
    }

    @Test
    public void aJackson2ResponseBodyUnderAReactorContextReachesTheServerSpan() {
        encodedResponse("j2", true);
    }

    @Test
    public void aJackson3ResponseBodyUnderAReactorContextReachesTheServerSpan() {
        encodedResponse("j3", true);
    }

    private void decodedRequest(boolean context, boolean decorated) {
        start();
        Map<String, Object> flow = map("server");
        if (decorated) {
            scenario("decorate", flow);
        }
        assertEquals("{\"n\":1}", decode(flow, context, "{\"n\":1}"));
        scenario("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertEquals("application/json", attrs.get("http.request.body.media_type"));
        assertEquals("counted before the decoder reads the buffer", 7L, attrs.get("http.request.body.size"));
        assertDuration(attrs.get("http.request.body.codec_duration"));
        assertFalse(attrs.containsKey("http.response.body.media_type"));
        assertEquals(1L, zabbix(REQ));
        assertEquals(0L, zabbix(RESP));
    }

    @Test
    public void aRequestBodyReachesTheServerSpan() {
        decodedRequest(false, false);
    }

    @Test
    public void aRequestBodyUnderAReactorContextReachesTheServerSpan() {
        decodedRequest(true, false);
    }

    @Test
    public void aRequestBodyOfADecoratedRequestReachesTheServerSpan() {
        decodedRequest(false, true);
    }

    @Test
    public void bothBodiesOfDecoratedMessagesReachOneSpan() {
        start();
        Map<String, Object> flow = map("server");
        scenario("decorate", flow);
        decode(flow, false, "{}");
        encode(flow, "j2", false, "abc");
        scenario("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertEquals(2L, attrs.get("http.request.body.size"));
        assertEquals(ONE + 2, attrs.get("http.response.body.size"));
    }

    @Test
    public void messagesThatHoldTheirDelegateInAFieldOnlyReachTheirSpan() {
        start();
        Map<String, Object> flow = map("server");
        call("MessageScenarios", "messages", flow, "field");
        decode(flow, false, "{}");
        encode(flow, "j2", false, "abc");
        scenario("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertEquals(2L, attrs.get("http.request.body.size"));
        assertEquals(ONE + 2, attrs.get("http.response.body.size"));
        assertEquals("application/json", attrs.get("http.response.body.media_type"));
    }

    @Test
    public void messagesWithoutAReadableNativeResponseRecordNothing() {
        for (String kind : new String[]{"opaque", "broken", "appBroken"}) {
            out.clear();
            start();
            Map<String, Object> flow = map("server");
            call("MessageScenarios", "messages", flow, kind);
            assertNull(kind, encode(flow, "j2", false, "abc"));
            scenario("end", flow);

            assertNoBody(only("SERVER"));
            assertNoMetrics();
        }
    }

    @Test
    public void aValueWrittenAfterTheRequestEndedChangesNothing() {
        start();
        Map<String, Object> flow = map("server");
        Map<String, Object> hints = map("hints");
        scenario("run", scenario("write", flow.get("response"), "j2", false, "application/json", "a", hints));
        scenario("end", flow);
        scenario("run", scenario("write", flow.get("response"), "j2", false, "application/json", "bcd", hints));

        assertEquals(ONE, only("SERVER").get("http.response.body.size"));
        assertEquals(1L, zabbix(RESP));
    }

    @Test
    public void theMediaTypeIsLowerCaseAndWithoutParameters() {
        start();
        Map<String, Object> flow = map("server");
        scenario("run", scenario("write", flow.get("response"), "j2", false, "Application/Vnd.API+json;charset=UTF-8",
            Arrays.asList("a", "b"), map("hints")));
        scenario("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertEquals("application/vnd.api+json", attrs.get("http.response.body.media_type"));
        assertEquals(2 * ONE, attrs.get("http.response.body.size"));
        assertDuration(attrs.get("http.response.body.codec_duration"));
    }

    private void runningTotals(String encoder) {
        start();
        Map<String, Object> flow = map("server");
        encode(flow, encoder, true, Arrays.asList("a", "b", "cd"));
        scenario("end", flow);

        assertEquals(3 * ONE + 1, only("SERVER").get("http.response.body.size"));
        assertEquals("one observation per value", 3L, zabbix(RESP));
    }

    @Test
    public void threeStreamedValuesOfJackson2AddUp() {
        runningTotals("j2");
    }

    @Test
    public void threeStreamedValuesOfJackson3AddUp() {
        runningTotals("j3");
    }

    private void clientRequest(String encoder, boolean context) {
        start();
        Map<String, Object> flow = map("client", encoder, context, "a");
        assertNull(flow.get("error"));
        scenario("respond", flow);

        Map<String, Object> attrs = only("CLIENT");
        assertEquals("application/json", attrs.get("http.request.body.media_type"));
        assertEquals(ONE, attrs.get("http.request.body.size"));
        assertDuration(attrs.get("http.request.body.codec_duration"));
        assertEquals(1L, zabbix(CLIENT));
        assertEquals(0L, zabbix(RESP));
    }

    @Test
    public void aWebClientRequestBodyReachesTheClientSpan() {
        clientRequest("j2", false);
    }

    @Test
    public void aWebClientRequestBodyOfJackson3UnderAContextReachesTheClientSpan() {
        clientRequest("j3", true);
    }

    @Test
    public void aFailingDecodeIsAMetricErrorAndTheExceptionIsUnchanged() {
        start();
        Map<String, Object> flow = map("server");
        Object error = decode(flow, false, "fail");
        assertEquals(IllegalArgumentException.class, error.getClass());
        assertEquals("malformed JSON", ((Throwable) error).getMessage());
        scenario("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertDuration(attrs.get("http.request.body.codec_duration"));
        assertFalse(attrs.containsKey("error.type"));
        assertEquals(1L, zabbix(REQ));
        assertEquals(1L, zabbix(REQ_ERRORS));
    }

    @Test
    public void aFailingEncodeHasADurationAndNoSize() {
        start();
        Map<String, Object> flow = map("server");
        assertEquals(IllegalStateException.class, encode(flow, "j2", false, "fail").getClass());
        scenario("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertDuration(attrs.get("http.response.body.codec_duration"));
        assertFalse(attrs.containsKey("http.response.body.size"));
        assertEquals(1L, zabbix("http.server.response.body.codec.errors[]"));
    }

    @Test
    public void aDecoderWithABridgeMethodIsCountedOnce() {
        start();
        Map<String, Object> flow = map("server");
        Map<String, Object> hints = map("hints");
        scenario("readMono", flow, false, "unused", hints);
        assertEquals("text", scenario("decodeString", "text", hints));
        assertEquals("text", scenario("decodeString", "text", hints));
        scenario("end", flow);

        assertEquals(8L, only("SERVER").get("http.request.body.size"));
        assertEquals(2L, zabbix(REQ));
    }

    @Test
    public void emptyHintsRecordNothing() {
        start();
        Map<String, Object> flow = map("server");
        scenario("run", scenario("write", flow.get("response"), "j2", false, "application/json", "a",
            map("noHints")));
        assertEquals("{}", scenario("run", scenario("readMono", flow, false, "{}", map("noHints"))));
        scenario("end", flow);

        assertNoBody(only("SERVER"));
        assertNoMetrics();
    }

    @Test
    public void aStreamingResponseRecordsNothing() {
        start();
        Map<String, Object> flow = map("server");
        scenario("run", scenario("write", flow.get("response"), "j2", false, "application/x-ndjson",
            Arrays.asList("a", "b"), map("hints")));
        scenario("end", flow);

        assertNoBody(only("SERVER"));
        assertNoMetrics();
    }

    @Test
    public void unknownHintsRecordNothing() {
        start();
        assertEquals("{}", scenario("decodeValue", "{}", new HashMap<String, Object>(
            Collections.singletonMap("a", "b"))));
        assertNoMetrics();
    }

    @Test
    public void aMessageOfNoOpenRequestRecordsNothing() {
        start();
        Map<String, Object> flow = map("server");
        Object write = scenario("write", flow.get("response"), "j2", false, "application/json", "a", map("hints"));
        Object read = scenario("readMono", flow, false, "{}", map("hints"));
        scenario("end", flow);
        assertNull(scenario("run", write));
        assertEquals("{}", scenario("run", read));

        assertNoBody(only("SERVER"));
        assertNoMetrics();
    }

    @Test
    public void anEndedClientSpanRecordsNothing() {
        start();
        Map<String, Object> flow = map("client", "j2", false, "a");
        scenario("respond", flow);
        assertEquals(1L, zabbix(CLIENT));
        scenario("encodeAgain", flow);

        assertEquals("nothing after the end", 1L, zabbix(CLIENT));
        assertEquals(ONE, only("CLIENT").get("http.request.body.size"));
    }

    @Test
    public void untracedRequestsStillFeedTheMetrics() {
        start("http.trace", "no");
        Map<String, Object> flow = map("server");
        encode(flow, "j2", false, "a");
        scenario("end", flow);
        Map<String, Object> client = map("client", "j2", false, "a");
        scenario("respond", client);

        assertTrue(out.isEmpty());
        assertEquals(1L, zabbix(RESP));
        assertEquals(1L, zabbix(CLIENT));
    }

    @Test
    public void withoutStatsTheSpanStillHasTheBody() {
        start("http.stats", "no");
        Map<String, Object> flow = map("server");
        encode(flow, "j2", false, "a");
        scenario("end", flow);

        assertEquals(ONE, only("SERVER").get("http.response.body.size"));
        assertNull(f.agent().getMetricStore().find("http.server.response.body.codec.duration"));
    }

    @Test
    public void everyReactiveProbeIsRegistered() {
        start();
        for (String p : PROBES) {
            assertTrue(p, f.sdefs().containsKey(p));
        }
    }

    @Test
    public void theGroupSwitchedOffRegistersNoProbe() {
        start("http.codec.instrument", "no");
        for (String p : PROBES) {
            assertFalse(p, f.sdefs().containsKey(p));
        }
        Map<String, Object> flow = map("server");
        encode(flow, "j2", false, "a");
        scenario("end", flow);
        assertNoBody(only("SERVER"));
    }
}
