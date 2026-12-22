package com.jitlogic.zorka.instrument.http;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * Failures inside the {@code http/spring-codec} Probes (headers, decorators, buffers and hints that throw) never
 * reach the application: the converter's or codec's result, returned buffer and exception are unchanged, and the
 * request still has its Span. The fault-injection kit ({@code FaultInjectionUnitTest}) covers every processor with
 * nulls, wrong types and hostile objects.
 */
public class SpringCodecModuleFaultUnitTest extends CodecTestBase {

    private Object reactive(String method, Object... args) {
        return call("ReactiveScenarios", method, args);
    }

    private Object hostile(String method, Object... args) {
        return call("HostileScenarios", method, args);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> server() {
        return (Map<String, Object>) reactive("server");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> hints() {
        return (Map<String, Object>) reactive("hints");
    }

    private Object write(Map<String, Object> flow, String body, Object hints) {
        return reactive("run", reactive("write", flow.get("response"), "j2", false, "application/json", body, hints));
    }

    private Object read(Map<String, Object> flow, String body, Object hints) {
        return reactive("run", reactive("readMono", flow, false, body, hints));
    }

    /** @return exceptions that left a processor of the Module (the agent contains and counts them) */
    private long processorErrors() {
        return f.sdefs().get("CODEC_WRITE").getFaults().errors();
    }

    @Test
    public void anMvcReadWithHostileHeadersKeepsItsResult() {
        start();
        assertEquals("value", hostile("mvcRead", null, false));
        assertEquals("value", hostile("mvcRead", null, true));
        assertEquals(2, spans("SERVER").size());
    }

    @Test
    public void anMvcReadWithHostileHeadersKeepsItsException() {
        start();
        RuntimeException failure = new IllegalArgumentException("malformed");
        assertSame(failure, hostile("mvcRead", failure, false));
        assertSame(failure, hostile("mvcRead", failure, true));
    }

    @Test
    public void anMvcWriteToAHostileResponseReturns() {
        start();
        assertNull(hostile("mvcWrite"));
        assertFalse(only("SERVER").containsKey("http.response.body.media_type"));
    }

    @Test
    public void messagesThatCannotBeUnwrappedLeaveTheCodecCallsUnchanged() {
        start();
        Map<String, Object> flow = server();
        hostile("messages", flow, true);
        assertEquals("{}", read(flow, "{}", hints()));
        assertEquals("malformed JSON", ((Throwable) read(flow, "fail", hints())).getMessage());
        assertNull(write(flow, "a", hints()));
        assertEquals("cannot encode", ((Throwable) write(flow, "fail", hints())).getMessage());
        reactive("end", flow);

        assertFalse(only("SERVER").containsKey("http.response.body.size"));
    }

    @Test
    public void aResponseWithoutReadableHeadersIsWritten() {
        start();
        Map<String, Object> flow = server();
        hostile("messages", flow, false);
        assertNull(write(flow, "a", hints()));
        reactive("end", flow);

        assertFalse(only("SERVER").containsKey("http.response.body.media_type"));
    }

    @Test
    public void aBufferWithoutReadableSizeIsDecodedAndTimed() {
        start();
        Map<String, Object> flow = server();
        Map<String, Object> hints = hints();
        reactive("readMono", flow, false, "unused", hints);
        assertEquals("{}", hostile("decode", "{}", hints));
        Object error = hostile("decode", "fail", hints);
        assertEquals(IllegalArgumentException.class, error.getClass());
        reactive("end", flow);

        Map<String, Object> attrs = only("SERVER");
        assertTrue(attrs.containsKey("http.request.body.codec_duration"));
        assertFalse(attrs.containsKey("http.request.body.size"));
        assertEquals(2L, zabbix("http.server.request.body.codec.calls[]"));
    }

    @Test
    public void theEncodersReturnedBufferAndExceptionAreUnchanged() {
        for (String kind : new String[]{"j2", "j3"}) {
            start();
            Map<String, Object> flow = server();
            Map<String, Object> hints = hints();
            reactive("write", flow.get("response"), kind, false, "application/json", "a", hints);
            for (boolean bad : new boolean[]{false, true}) {
                Object[] ret = (Object[]) hostile("encode", kind, "a", bad, hints);
                assertNotNull(ret[0]);
                assertSame("the factory's buffer", ret[0], ret[1]);
            }
            Object[] failed = (Object[]) hostile("encode", kind, "fail", false, hints);
            assertEquals("cannot encode", ((Throwable) failed[1]).getMessage());
            reactive("end", flow);
            assertTrue(only("SERVER").containsKey("http.response.body.codec_duration"));
            assertEquals("a buffer without a size is still a call", 3L,
                zabbix("http.server.response.body.codec.calls[]"));
            out.clear();
            f.close();
            f = null;
        }
    }

    @Test
    public void hostileHintsLeaveTheCodecCallsUnchanged() {
        start();
        Map<String, Object> flow = server();
        Object hints = hostile("hints");
        assertNull(write(flow, "a", hints));
        assertEquals("{}", hostile("decode", "{}", hints));
        reactive("end", flow);

        assertEquals(1, spans("SERVER").size());
        assertEquals("no processor failed", 0L, processorErrors());
    }

    @Test
    public void aFailingDecodeRelayKeepsTheReadsResultAndException() {
        start();
        Map<String, Object> flow = server();
        Object hints = hostile("hintsFailingIn", "decodeRelay");
        assertEquals("{}", read(flow, "{}", hints));
        assertEquals("malformed JSON", ((Throwable) read(flow, "fail", hints)).getMessage());
        reactive("end", flow);

        assertEquals("both reads met the fault", 2, hostile("faults", hints));
        assertFalse(only("SERVER").containsKey("http.request.body.codec_duration"));
        assertEquals("no processor failed", 0L, processorErrors());
    }

    @Test
    public void aFailingMergeRelayKeepsTheMergedMap() {
        start();
        reactive("write", server().get("response"), "j2", false, "application/json", "a", hints());
        Object hints = hostile("hintsFailingIn", "mergeRelay");
        Map<String, Object> expected = new java.util.HashMap<String, Object>();
        expected.put("hint", "value");
        expected.put("k", "v");

        assertEquals(expected, app.call("org.springframework.core.codec.Hints", "merge", hints, "k", "v"));
        assertEquals("the merge met the fault", 1, hostile("faults", hints));
        assertEquals("no processor failed", 0L, processorErrors());
    }
}
