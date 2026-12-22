package com.jitlogic.zorka.instrument.libs.websocket;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Like every Module's Spans, the {@code websocket} traces carry the agent attributes ({@code agent.attrs.*}), their
 * {@code component} and their thread, servlet messages, Reactor Netty frames and STOMP dispatches alike.
 */
public class WebSocketAgentAttrsUnitTest extends WebSocketTestBase {

    @Before
    public void setUp() {
        start("agent.attrs.local.service", "ws-svc");
    }

    @Test
    public void everyTraceCarriesTheAgentAttributesItsComponentAndItsThread() {
        messages("spring", "/ws/echo", "a");
        call("frames", "/ws/echo", Arrays.asList("text"));
        call("stomp", "/app/greet", "greet", "x");

        List<TraceRecord> t = ws();
        assertEquals(describe(out), 3, t.size());
        for (TraceRecord r : t) {
            assertEquals(describe(out), "ws-svc", attrs(r).get("local.service"));
            assertEquals("websocket", attrs(r).get("component"));
            assertEquals(String.valueOf(Thread.currentThread().getId()), attrs(r).get("thread.id"));
            assertEquals(Thread.currentThread().getName(), attrs(r).get("thread.name"));
        }
    }
}
