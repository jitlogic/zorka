package com.jitlogic.zorka.instrument.libs.webflux;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * Application objects that fail every access of the {@code WEBFLUX_STREAM_*} Probes (response content type, SSE data,
 * encoded buffers, hints whose {@code hashCode}/{@code equals} throw in {@code Hints.merge}) and an encoder that throws: the encode results and the exception are unchanged, the request ends
 * once in the stream metric, and nothing reaches the processor guard.
 */
public class WebFluxStreamFaultUnitTest extends WebFluxTestBase {

    @Test
    @SuppressWarnings("unchecked")
    public void hostileStreamObjectsLeaveTheResultsUnchanged() throws Exception {
        start();
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        Class<?> enc = app.loadClass("com.example.webflux.HostileStream$HostileEncoder");

        Map<String, Object> r = (Map<String, Object>) app.call("com.example.webflux.StreamScenarios", "hostile");

        assertSame(enc.getField("BUFFER").get(null), r.get("encoded"));
        assertSame(enc.getField("FAILURE").get(null), r.get("thrown"));
        assertEquals("v", ((Map<String, Object>) r.get("merged")).get("k"));
        assertEquals("[h] ", ((Map<String, Object>) r.get("mergedKey")).get("logPrefix"));
        Map<String, Object> a = attrs(onlyServerSpan());
        assertEquals("the SSE writer attached it", Boolean.TRUE, a.get("http.response.streaming"));
        assertEquals(2L, a.get("http.response.stream.events"));
        assertEquals(0L, a.get("http.response.stream.size"));
        assertEquals(1L, ((Number) f.zabbix("http.server.stream.calls[]")).longValue());
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
