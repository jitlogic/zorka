package com.jitlogic.zorka.instrument.libs.webflux;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * W5 of {@code libs/websocket} with {@code http} and {@code libs/webflux}: a reactive WebSocket upgrade ends the
 * exchange's server Span once with status 101, though the upgrade's publisher lasts as long as the session (AC 1).
 */
public class WebSocketUpgradeUnitTest extends WebFluxTestBase {

    @Test
    public void upgradeEndsTheServerSpanOnceWith101() {
        startWith(new String[]{"http", "libs/webflux", "libs/websocket"});
        Map<String, Object> r = serve("uri", "/ws/echo", "route", "/ws/{x}", "functional", true,
            "action", "upgrade", "end", "none");

        assertEquals("upgraded", r.get("body"));
        TraceRecord span = onlyServerSpan();
        assertEquals("101", attrs(span).get("http.response.status_code"));
        assertEquals(1L, calls("GET,/ws/{x},101"));
        assertEquals(0.0, active(), 0.0);

        app.call(APP, "end", r.get("ops"), null, "complete");

        assertEquals(describe(out), 1, serverSpans().size());
        assertEquals(1L, calls("GET,/ws/{x},101"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void withoutTheModuleTheUpgradeLeavesTheRequestOpen() {
        startWith(new String[]{"http", "libs/webflux"});
        serve("uri", "/ws/echo", "route", "/ws/{x}", "functional", true, "action", "upgrade", "end", "none");

        assertEquals(1.0, active(), 0.0);
    }
}
