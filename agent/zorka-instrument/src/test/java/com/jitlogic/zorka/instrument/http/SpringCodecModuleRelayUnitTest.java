package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The relay of {@code http/spring-codec}: the hints maps of the generic writer and reader lead to their HTTP message,
 * also through the copies {@code Hints.merge} makes; empty maps and streaming responses get no entry, and the table
 * is bounded by {@code tracer.async.max}.
 */
public class SpringCodecModuleRelayUnitTest extends CodecTestBase {

    private RequestRegistry<CodecMessage> relay() {
        return f.module(SpringCodecModule.class).relay();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> server() {
        return (Map<String, Object>) call("ReactiveScenarios", "server");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> hints() {
        return (Map<String, Object>) call("ReactiveScenarios", "hints");
    }

    private Object write(Object message, String contentType, Map<String, Object> hints) {
        return call("ReactiveScenarios", "write", message, "j2", false, contentType, "a", hints);
    }

    @Test
    public void aWriteLeadsItsHintsToItsMessage() {
        start();
        Map<String, Object> flow = server();
        Map<String, Object> hints = hints();
        write(flow.get("response"), "application/json", hints);

        CodecMessage m = relay().get(hints);
        assertNotNull(m);
        assertSame(m, relay().get(flow.get("response")));
    }

    @Test
    public void anEmptyHintsMapIsNeverAKey() {
        start();
        Map<String, Object> flow = server();
        write(flow.get("response"), "application/json", Collections.<String, Object>emptyMap());

        assertEquals(0, relay().size());
    }

    @Test
    public void aStreamingResponseGetsNoEntry() {
        start();
        for (String ct : Arrays.asList("text/event-stream", "application/x-ndjson", "application/stream+json")) {
            Map<String, Object> flow = server();
            write(flow.get("response"), ct, hints());
        }
        assertEquals(0, relay().size());
    }

    @Test
    public void aResponseWithoutAnOpenRequestGetsNoEntry() {
        start();
        Map<String, Object> flow = server();
        call("ReactiveScenarios", "decorate", flow);
        call("ReactiveScenarios", "end", flow);
        write(flow.get("response"), "application/json", hints());

        assertEquals(0, relay().size());
    }

    @Test
    public void aReadLeadsTheDecodersHintsToTheServerRequest() {
        start();
        Map<String, Object> flow = server();
        Map<String, Object> hints = hints();
        call("ReactiveScenarios", "readMono", flow, false, "{}", hints);

        assertNotNull(relay().get(hints));
        assertSame(relay().get(hints), relay().get(flow.get("request")));
    }

    @Test
    public void aReadOfNoOpenServerRequestLeadsNowhere() {
        start();
        Map<String, Object> flow = server();
        call("ReactiveScenarios", "end", flow);
        call("ReactiveScenarios", "readMono", flow, false, "{}", hints());

        assertEquals(0, relay().size());
    }

    @Test
    public void aMergedCopyInheritsTheEntryOfItsMap() {
        start();
        Map<String, Object> flow = server();
        Map<String, Object> hints = hints();
        write(flow.get("response"), "application/json", hints);
        String h = "org.springframework.core.codec.Hints";

        Object merged = app.call(h, "merge", hints, "reactor.util.context.ContextView", "ctx");
        assertSame(relay().get(hints), relay().get(merged));
        Object both = app.call(h, "merge", Collections.singletonMap("x", "y"), merged);
        assertSame("either argument", relay().get(hints), relay().get(both));
        Object same = app.call(h, "merge", hints, Collections.emptyMap());
        assertSame(hints, same);
        Object unrelated = app.call(h, "merge", Collections.singletonMap("x", "y"), "k", "v");
        assertNull(relay().get(unrelated));
    }

    @Test
    public void theTableNeverExceedsItsBound() {
        start("tracer.async.max", "4");
        long before = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        for (int i = 0; i < 3; i++) {
            write(server().get("response"), "application/json", hints());
        }

        assertEquals(4, relay().size());
        assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW) - before);
    }

    @Test
    public void aPartOfAMultipartRequestLeadsNowhere() {
        start();
        Map<String, Object> flow = server();
        call("ReactiveScenarios", "part", flow);
        Map<String, Object> hints = hints();
        call("ReactiveScenarios", "readMono", flow, false, "{}", hints);

        assertNull(relay().get(hints));
        assertEquals(0, relay().size());
    }

    /** One request with a body in and out, then its end; the flow and hints are kept, so no key is collected. */
    private void endedRequest(List<Object> held) {
        Map<String, Object> flow = server();
        Map<String, Object> in = hints();
        Map<String, Object> out = hints();
        held.addAll(Arrays.asList(flow, in, out));
        call("ReactiveScenarios", "run", call("ReactiveScenarios", "readMono", flow, true, "{}", in));
        call("ReactiveScenarios", "run",
            call("ReactiveScenarios", "write", flow.get("response"), "j2", true, "application/json", "a", out));
        call("ReactiveScenarios", "end", flow);
    }

    @Test
    public void endedRequestsMakeRoomForNewOnes() {
        start("tracer.async.max", "8");
        long before = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        List<Object> held = new ArrayList<Object>();
        for (int i = 0; i < 10; i++) {
            endedRequest(held);
        }

        assertEquals(10L, zabbix("http.server.request.body.codec.calls[]"));
        assertEquals(10L, zabbix("http.server.response.body.codec.calls[]"));
        assertEquals(before, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
        assertTrue(relay().size() <= 8);
    }

    @Test
    public void endedClientRequestsMakeRoomForNewOnes() {
        start("tracer.async.max", "8");
        long before = AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW);
        List<Object> held = new ArrayList<Object>();
        for (int i = 0; i < 10; i++) {
            Object flow = call("ReactiveScenarios", "client", "j2", false, "a");
            held.add(flow);
            call("ReactiveScenarios", "respond", flow);
            KeyedClientFixture.pastGrace(f.module(HttpModule.class), ((Map<?, ?>) flow).get("request"));
        }

        assertEquals(10L, zabbix("http.client.request.body.codec.calls[]"));
        assertEquals(before, AgentDiagnostics.get(AgentDiagnostics.ASYNC_OVERFLOW));
    }

    @Test
    public void anEntryIsDoneOnceItsRequestWasOpenAndEnded() {
        Object nat = new Object();
        Object msg = new Object();
        boolean[] open = {false};
        CodecMessage m = new CodecMessage(msg, nat, n -> n == nat && open[0]);
        m.registered = System.nanoTime();
        assertFalse("a WebClient message is linked before its request is known", m.evictable());
        open[0] = true;
        assertFalse(m.evictable());
        open[0] = false;
        assertTrue(m.evictable());

        CodecMessage never = new CodecMessage(msg, nat, n -> false);
        never.registered = System.nanoTime() - CodecMessage.UNSEEN_NANOS - 1;
        assertTrue("its request is not monitored", never.evictable());
    }

    @Test
    public void anEntryWhoseRequestOpensDuringTheCheckIsKept() {
        CodecMessage[] m = new CodecMessage[1];
        m[0] = new CodecMessage(new Object(), this, n -> {
            if (m[0] != null) {
                m[0].seenOpen(); // another thread: the request opens and a codec call is recorded, after this lookup
            }
            return false;
        });
        m[0].registered = System.nanoTime();

        assertFalse(m[0].evictable());
    }
}
