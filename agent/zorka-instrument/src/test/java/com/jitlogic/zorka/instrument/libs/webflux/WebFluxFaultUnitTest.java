package com.jitlogic.zorka.instrument.libs.webflux;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * Application objects that fail every access of the {@code libs/webflux} Probes (request headers, route pattern) leave
 * the request's result unchanged and still end its Span once; nothing reaches the processor guard. The fault-injection
 * kit ({@code FaultInjectionUnitTest}) covers every processor with nulls, wrong types and hostile objects.
 */
public class WebFluxFaultUnitTest extends WebFluxTestBase {

    @Test
    public void hostileHeadersAndPatternLeaveTheRequestUnchangedAndEndItsSpanOnce() {
        start();
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = serve("uri", "/webflux/items/4", "route", "/webflux/items/{id}", "action", "ok",
            "hostile", true);

        assertEquals("item:4", r.get("body"));
        assertEquals(200, r.get("status"));
        assertNull(r.get("thrown"));
        Map<String, Object> a = attrs(onlyServerSpan());
        assertNull(a.get("http.route"));
        assertNull(a.get("user_agent.original"));
        assertEquals("com.example.webflux.ItemsController.item", a.get("code.function.name"));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        assertEquals(1L, calls("GET,(unmatched),200"));
    }
}
