package com.jitlogic.zorka.instrument.http;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * {@code http/spring-codec} on Spring MVC: the read and write converter call sites set the body attributes of the
 * servlet server Span the thread is bound to and feed the server codec metrics.
 */
public class SpringCodecModuleMvcUnitTest extends CodecTestBase {

    private static final String REQ = "http.server.request.body.codec.calls[]";
    private static final String RESP = "http.server.response.body.codec.calls[]";

    static final String[] PROBES = {"CODEC_MVC_READ", "CODEC_MVC_WRITE"};

    private void tearDownAgent() {
        try {
            stopAgent();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        f = null;
        out.clear();
    }

    private static double seconds(Object v) {
        assertTrue(String.valueOf(v), v instanceof Double);
        return (Double) v;
    }

    @Test
    public void aRequestBodyReadSetsMediaTypeSizeAndDuration() {
        start();
        assertNull(call("MvcScenarios", "read", true, "application/json;charset=UTF-8", 27L, null));

        Map<String, Object> attrs = only("SERVER");
        assertEquals("application/json", attrs.get("http.request.body.media_type"));
        assertEquals(27L, attrs.get("http.request.body.size"));
        assertTrue(seconds(attrs.get("http.request.body.codec_duration")) > 0);
        assertFalse(attrs.containsKey("http.response.body.media_type"));
        assertEquals(1L, zabbix(REQ));
        assertEquals(0L, zabbix(RESP));
    }

    @Test
    public void aRequestWithoutContentLengthKeepsTheServersSize() {
        start();
        call("MvcScenarios", "read", true, "Application/JSON", -1L, null);

        Map<String, Object> attrs = only("SERVER");
        assertEquals("application/json", attrs.get("http.request.body.media_type"));
        assertEquals("the servlet's getContentLengthLong", 12L, attrs.get("http.request.body.size"));
        assertTrue(attrs.containsKey("http.request.body.codec_duration"));
    }

    @Test
    public void aResponseBodyWriteSetsTheResponseHeadersAfterTheCall() {
        start();
        call("MvcScenarios", "write", true, "text/plain;charset=ISO-8859-1", 5L);

        Map<String, Object> attrs = only("SERVER");
        assertEquals("text/plain", attrs.get("http.response.body.media_type"));
        assertEquals(5L, attrs.get("http.response.body.size"));
        assertTrue(seconds(attrs.get("http.response.body.codec_duration")) > 0);
        assertEquals(1L, zabbix(RESP));
    }

    @Test
    public void aStreamedResponseBodyHasNoSize() {
        start();
        call("MvcScenarios", "write", true, "application/json", -1L);

        Map<String, Object> attrs = only("SERVER");
        assertEquals("application/json", attrs.get("http.response.body.media_type"));
        assertFalse(attrs.containsKey("http.response.body.size"));
    }

    @Test
    public void aFailingReadRecordsItsDurationAndAMetricErrorButNoSpanError() {
        start();
        RuntimeException failure = new IllegalArgumentException("malformed");
        assertSame("the exception is unchanged", failure,
            call("MvcScenarios", "read", true, "application/json", 3L, failure));

        Map<String, Object> attrs = only("SERVER");
        assertTrue(attrs.containsKey("http.request.body.codec_duration"));
        assertFalse(attrs.containsKey("error.type"));
        assertEquals("an error is a call", 1L, zabbix(REQ));
        assertEquals(1L, zabbix("http.server.request.body.codec.errors[]"));
    }

    @Test
    public void nothingIsRecordedWithoutABoundServerRequest() {
        start();
        call("MvcScenarios", "read", false, "application/json", 3L, null);
        call("MvcScenarios", "write", false, "application/json", 3L);

        assertTrue(spans("SERVER").isEmpty());
        assertEquals(0L, zabbix(REQ));
        assertEquals(0L, zabbix(RESP));
    }

    @Test
    public void everyProbeIsInGroupHttpCodec() {
        start();
        for (String p : PROBES) {
            assertTrue(p, f.sdefs().containsKey(p));
        }
        tearDownAgent();
        start("http.codec.instrument", "no");
        for (String p : PROBES) {
            assertFalse(p, f.sdefs().containsKey(p));
        }
        assertNull(f.agent().getMetricStore().find("http.server.request.body.codec.duration"));
        call("MvcScenarios", "read", true, "application/json", 3L, null);
        assertFalse(only("SERVER").containsKey("http.request.body.media_type"));
    }

    @Test
    public void untracedRequestsStillFeedTheMetrics() {
        start("http.trace", "no");
        call("MvcScenarios", "write", true, "application/json", 3L);

        assertTrue(spans("SERVER").isEmpty());
        assertEquals(1L, zabbix(RESP));
    }

    @Test
    public void aPartOfAMultipartRequestIsNotItsBody() {
        start();
        call("MvcScenarios", "readPart", "application/json", 27L);

        Map<String, Object> attrs = only("SERVER");
        assertFalse(attrs.containsKey("http.request.body.media_type"));
        assertFalse(attrs.containsKey("http.request.body.codec_duration"));
        assertEquals("the servlet's getContentLengthLong", 12L, attrs.get("http.request.body.size"));
        assertEquals(0L, zabbix(REQ));
    }
}
