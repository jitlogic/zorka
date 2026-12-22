package com.jitlogic.zorka.instrument.libs.websocket;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;

/** The WebSocket fakes load child first through the agent's transformer and behave as Spring and Reactor Netty do. */
public class WebSocketFakesUnitTest {

    private static final List<String> TWO = Arrays.asList("a", "b");

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(TransformingLoader loader, String method, Object... args) {
        return (Map<String, Object>) loader.call(WebSocketFixture.APP, method, args);
    }

    @Test
    public void fakesBehaveWithoutModules() throws Exception {
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).start()) {
            TransformingLoader l = new TransformingLoader(f.agent(), WebSocketFixture.PREFIXES);
            assertNotSame(org.springframework.web.socket.WebSocketHandler.class,
                l.loadClass("org.springframework.web.socket.WebSocketHandler"));

            Map<String, Object> r = call(l, "messages", "decorated", "/ws/echo", TWO);
            assertEquals(TWO, r.get("seen"));
            assertNull(r.get("thrown"));

            assertEquals(IllegalArgumentException.class.getName(),
                call(l, "messages", "throwing", "/ws/fail", TWO).get("thrown"));

            r = call(l, "messages", "springFailing", "/ws/fail", TWO);
            assertNull(r.get("thrown"));
            assertEquals(Boolean.FALSE, r.get("open"));

            r = call(l, "messages", "stomp", "/stomp", TWO);
            assertEquals(TWO, r.get("frames"));

            r = call(l, "messages", "sockjs:spring", "/sockjs/000/abc/websocket", TWO);
            assertEquals(TWO, r.get("seen"));
            r = call(l, "messages", "sockjs:stomp", "/sockjs/000/abc/websocket", TWO);
            assertEquals(TWO, r.get("frames"));
            r = call(l, "messages", "xhr:spring", "/sockjs/000/abc/xhr_send", TWO);
            assertEquals(TWO, r.get("seen"));

            r = call(l, "frames", "/ws/echo?x=1", Arrays.asList("text", "binary", "continuation", "close", "ping",
                "pong"));
            assertEquals(Arrays.asList("text", "binary", "continuation"), r.get("delivered"));
            assertEquals(Boolean.TRUE, r.get("closed"));

            assertEquals(Collections.emptyList(), call(l, "stomp", "/app/greet", "greet", "x").get("handled"));
            assertEquals(Collections.singletonList(IllegalStateException.class.getName()),
                call(l, "stomp", "/app/boom", "boom", "x").get("handled"));

            Object s = l.call(WebSocketFixture.APP, "reactiveSession", "/ws/echo");
            l.call(WebSocketFixture.APP, "close", s);
            Object n = l.call(WebSocketFixture.APP, "connect", "sockjs:spring", "/sockjs/000/abc/websocket");
            l.call(WebSocketFixture.APP, "close", n);
        }
    }
}
