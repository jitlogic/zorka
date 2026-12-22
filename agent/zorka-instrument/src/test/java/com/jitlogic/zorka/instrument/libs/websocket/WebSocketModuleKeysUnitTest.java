package com.jitlogic.zorka.instrument.libs.websocket;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code websocket.instrument = no}: no Probe, no gauge (AC 4); {@code tracer = no}: only the session and upgrade
 * Probes, and the gauge (Decision 6).
 */
public class WebSocketModuleKeysUnitTest extends WebSocketTestBase {

    /** Messages, frames, a STOMP dispatch; @return two open sessions (servlet, reactive) */
    private Object[] traffic() {
        messages("plain", "/ws/echo", "a");
        call("frames", "/ws/echo", Arrays.asList("text"));
        call("stomp", "/app/greet", "greet", "x");
        Object[] open = {app.call(WebSocketFixture.APP, "connect", "spring", "/ws/echo"),
            app.call(WebSocketFixture.APP, "reactiveSession", "/ws/echo")};
        app.call(WebSocketFixture.APP, "close", app.call(WebSocketFixture.APP, "connect", "plain", "/ws/echo"));
        return open;
    }

    private List<String> probes() {
        List<String> ret = new ArrayList<String>();
        for (String sdef : f.sdefs().keySet()) {
            if (sdef.startsWith("WEBSOCKET_")) {
                ret.add(sdef);
            }
        }
        java.util.Collections.sort(ret);
        return ret;
    }

    @Test
    public void groupOffRegistersNoProbeAndExportsNoGauge() {
        start("websocket.instrument", "no");
        traffic();

        assertEquals(new ArrayList<String>(), probes());
        assertEquals(describe(out), 0, ws().size());
        assertEquals(-1.0, gauge(), 0.0);
        assertNull(f.agent().getMetricStore().find("websocket.server.active_sessions"));
        assertNull(f.agent().getZabbixKeyRegistry().lookup("websocket.sessions.value"));
    }

    @Test
    public void tracerOffKeepsTheSessionAndUpgradeProbesAndTheGauge() {
        start(false);
        Object[] open = traffic();

        assertEquals(Arrays.asList("WEBSOCKET_REACTIVE_SESSION", "WEBSOCKET_SESSION", "WEBSOCKET_UPGRADE"), probes());
        assertTrue(ws().isEmpty());
        assertEquals(2, open.length);
        assertEquals(2.0, gauge(), 0.0);
        assertNotNull(f.agent().getZabbixKeyRegistry().lookup("websocket.sessions.value"));
    }
}
