package com.jitlogic.zorka.instrument.libs.websocket;

import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.TransformingLoader;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * Objects that fail every read only the Probes make (a session URI, a decorator's innermost handler, a handler
 * method's bean type, the operations' URI, a session's open state) leave the handler calls, their exceptions, the
 * STOMP error handling and the frame delivery as they are without the agent; nothing reaches the processor guard and
 * the gauge observer does not fail (AC 3). The fault-injection kit ({@code FaultInjectionUnitTest}) covers every
 * processor with nulls, wrong types and hostile objects.
 */
public class WebSocketModuleFaultUnitTest extends WebSocketTestBase {

    private static final List<String> TWO = Arrays.asList("a", "b");

    private static final Object[][] SCENARIOS = {
        {"messages", "hostileSession:spring", "/ws/echo", TWO},
        {"messages", "hostileSession:springFailing", "/ws/fail", TWO},
        {"messages", "hostileSession:throwing", "/ws/fail", TWO},
        {"messages", "hostileDecorator", "/ws/echo", TWO},
        {"messages", "hostileFailing", "/ws/fail", TWO},
        {"messages", "sockjs:springFailing", "/sockjs/000/abc/websocket", TWO},
        {"messages", "sockjs:stomp", "/sockjs/000/abc/websocket", TWO},
        {"messages", "xhr:spring", "/x", TWO},
        {"messages", "stomp", "/stomp", TWO},
        {"frames", "/ws/echo", Arrays.asList("text", "close", "binary", "ping", "continuation"), true},
        {"frames", "", Arrays.asList("text", "pong"), false},
        {"stomp", "/app/boom", "boom", "x", true},
        {"stomp", "/app/greet", "greet", "x", true},
        {"stomp", "/app/boom", "boom", "x", false},
    };

    private static Object run(TransformingLoader loader, Object[] s) {
        try {
            return loader.call(WebSocketFixture.APP, (String) s[0], Arrays.copyOfRange(s, 1, s.length));
        } catch (RuntimeException e) {
            return "thrown " + e;
        }
    }

    /** Failures of this Module's processors, as the processor guard counted them. */
    private long processorErrors() {
        long n = 0;
        int sdefs = 0;
        for (SpyDefinition sdef : f.sdefs().values()) {
            if (sdef.getName().startsWith("WEBSOCKET_")) {
                sdefs++;
                n += sdef.getFaults().errors();
            }
        }
        assertEquals(8, sdefs);
        return n;
    }

    @Test
    public void everyScenarioGivesWhatItGivesWithoutTheAgent() {
        start();
        try (InstrumentFixture plain = InstrumentFixture.builder().tracer(false).start()) {
            for (Object[] s : SCENARIOS) {
                Object expected = run(new TransformingLoader(plain.agent(), WebSocketFixture.PREFIXES), s);
                Object actual = run(new TransformingLoader(f.agent(), WebSocketFixture.PREFIXES), s);
                assertEquals(Arrays.toString(s), String.valueOf(expected), String.valueOf(actual));
            }
        }
        assertEquals("processor failures", 0, processorErrors());
    }

    @Test
    public void hostileSessionIsDroppedByTheGaugeObserver() {
        start();
        Object hostile = app.call(WebSocketFixture.APP, "hostileReactiveSession", "/ws/echo");
        Object open = app.call(WebSocketFixture.APP, "reactiveSession", "/ws/echo");

        assertEquals(1.0, gauge(), 0.0);
        assertEquals(1.0, gauge(), 0.0);
        assertEquals(hostile.getClass().getName(), "com.example.websocket.Hostile$ReactiveSession");
        app.call(WebSocketFixture.APP, "close", open);
    }

    @Test
    public void hostileReadsStillTraceTheMessage() {
        start();
        messages("hostileSession:springFailing", "/ws/fail", "x");
        call("frames", "/ws/echo", Arrays.asList("text"), true);
        call("stomp", "/app/boom", "boom", "x", true);

        assertEquals(describe(out), 3, ws().size());
    }
}
