package com.jitlogic.zorka.instrument.libs.websocket;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * STOMP Probes of {@code libs/websocket} (AC 1, STOMP part): W3 on {@code handleMatch} (bridge and typed method),
 * W4 on {@code processHandlerMethodException}.
 */
public class WebSocketStompUnitTest extends WebSocketTestBase {

    @Before
    public void setUp() {
        start();
    }

    @Test
    public void dispatchThroughBridgeAndTypedHandleMatchIsOneTrace() {
        Map<String, Object> r = call("stomp", "/app/greet", "greet", "secret-payload");

        assertEquals(Collections.emptyList(), r.get("handled"));
        TraceRecord t = onlyWs();
        Map<String, Object> a = attrs(t);
        assertEquals("websocket", a.get("component"));
        assertEquals("/app/greet", a.get("messaging.destination.name"));
        assertEquals("com.example.websocket.GreetingController.greet", a.get("code.function.name"));
        assertNull(a.get("url.path"));
        assertFalse(isError(t));
        assertFalse(a.toString(), a.toString().contains("secret"));
        assertFalse(a.toString(), a.toString().contains("session-1"));
    }

    @Test
    public void handlerExceptionMarksTheError() {
        Map<String, Object> r = call("stomp", "/app/boom", "boom", "x");

        assertEquals(Collections.singletonList(IllegalStateException.class.getName()), r.get("handled"));
        TraceRecord t = onlyWs();
        assertTrue(isError(t));
        assertEquals(IllegalStateException.class.getName(), attrs(t).get("error.type"));
        assertEquals("com.example.websocket.GreetingController.boom", attrs(t).get("code.function.name"));
    }

    @Test
    public void handlerExceptionOutsideADispatchMarksNothing() {
        call("processException");

        assertEquals(describe(out), 0, ws().size());
    }
}
