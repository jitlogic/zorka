package com.jitlogic.zorka.instrument.libs.websocket;

import com.example.http.mvc.MvcRequest;
import com.example.http.mvc.MvcResponse;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Message Probes of {@code libs/websocket} on real instrumented calls through the fakes (AC 1, servlet and Reactor
 * Netty parts): W1 on the outermost servlet handler of a chain, W1e on Spring's exception decorator, W2 on Reactor
 * Netty's inbound frames.
 */
public class WebSocketModuleUnitTest extends WebSocketTestBase {

    private static final String ECHO = "com.example.websocket.EchoHandler.handleMessage";
    private static final String FAILING = "com.example.websocket.FailingHandler.handleMessage";

    @Before
    public void setUp() {
        start();
    }

    @Test
    public void messageThroughTwoDecoratorsIsOneTraceNamedAfterTheAppHandler() {
        Map<String, Object> r = messages("decorated", "/ws/echo?token=secret", "hi");

        assertEquals(Arrays.asList("hi"), r.get("seen"));
        TraceRecord t = onlyWs();
        Map<String, Object> a = attrs(t);
        assertEquals("websocket", a.get("component"));
        assertEquals("/ws/echo", a.get("url.path"));
        assertEquals(ECHO, a.get("code.function.name"));
        assertFalse(isError(t));
        assertFalse(a.toString(), a.toString().contains("secret"));
        assertFalse(a.toString(), a.toString().contains("hi"));
    }

    @Test
    public void everyMessageIsItsOwnTrace() {
        messages("spring", "/ws/echo", "a", "b", "c");

        List<TraceRecord> t = ws();
        assertEquals(describe(out), 3, t.size());
        for (TraceRecord r : t) {
            assertEquals(ECHO, attrs(r).get("code.function.name"));
        }
    }

    @Test
    public void plainHandlerIsTracedToo() {
        messages("plain", "/ws/echo", "a");

        assertEquals(ECHO, attrs(onlyWs()).get("code.function.name"));
    }

    @Test
    public void stompChainGivesNoTrace() {
        Map<String, Object> r = messages("stomp", "/stomp", "SEND\ndestination:/app/greet\n\nx\u0000");

        assertEquals(1, ((List<?>) r.get("frames")).size());
        assertEquals(describe(out), 0, ws().size());
    }

    @Test
    public void throwingHandlerGivesAnErrorTraceAndTheExceptionReachesTheCaller() {
        Map<String, Object> r = messages("throwing", "/ws/fail", "x");

        assertEquals(IllegalArgumentException.class.getName(), r.get("thrown"));
        TraceRecord t = onlyWs();
        assertTrue(isError(t));
        assertEquals(IllegalArgumentException.class.getName(), attrs(t).get("error.type"));
        assertEquals(FAILING, attrs(t).get("code.function.name"));
    }

    @Test
    public void exceptionCaughtBySpringsDecoratorMarksTheError() {
        Map<String, Object> r = messages("springFailing", "/ws/fail", "x");

        assertNull(r.get("thrown"));
        assertEquals(Boolean.FALSE, r.get("open"));
        TraceRecord t = onlyWs();
        assertTrue(isError(t));
        assertEquals(IllegalArgumentException.class.getName(), attrs(t).get("error.type"));
    }

    @Test
    public void exceptionDecoratorOutsideAMessageMarksNothing() throws Exception {
        app.call(WebSocketFixture.APP, "connect", "springFailing", "/ws/fail");

        assertEquals(describe(out), 0, ws().size());
    }

    @Test
    public void sockJsWebSocketTransportIsTracedOnceWithoutTheSessionPart() {
        Map<String, Object> r = messages("sockjs:spring", "/sockjs/000/abc/websocket", "a", "b");

        assertEquals(Arrays.asList("a", "b"), r.get("seen"));
        List<TraceRecord> t = ws();
        assertEquals(describe(out), 2, t.size());
        for (TraceRecord x : t) {
            assertEquals("/sockjs", attrs(x).get("url.path"));
            assertEquals(ECHO, attrs(x).get("code.function.name"));
        }
    }

    @Test
    public void sockJsStompGivesNoTrace() {
        messages("sockjs:stomp", "/sockjs/000/abc/websocket", "SEND");

        assertEquals(describe(out), 0, ws().size());
    }

    @Test
    public void sockJsFailureMarksTheError() {
        messages("sockjs:springFailing", "/sockjs/000/abc/websocket", "x");

        TraceRecord t = onlyWs();
        assertTrue(isError(t));
        assertEquals(IllegalArgumentException.class.getName(), attrs(t).get("error.type"));
    }

    @Test
    public void sockJsHttpTransportDropsTheSessionPart() {
        messages("xhr:spring", "/app/sockjs/000/abc/xhr_send", "a");

        TraceRecord t = onlyWs();
        assertEquals("/app/sockjs", attrs(t).get("url.path"));
        assertEquals(ECHO, attrs(t).get("code.function.name"));
    }

    /** Runs {@code body} inside a servlet request, whose {@code http} server Span the agent traces. */
    private void inRequest(Runnable body) throws Exception {
        Object servlet = app.loadClass("com.example.http.TestServlet").getConstructor(Runnable.class)
            .newInstance(body);
        ((javax.servlet.Servlet) servlet).service(new MvcRequest("POST", "/app/sockjs/000/abc/xhr_send"),
            new MvcResponse());
    }

    /** @return true when the Call Tree of {@code r} has the method {@code nested} began at */
    private static boolean calls(TraceRecord r, TraceRecord nested) {
        if (r.getClassId() == nested.getClassId() && r.getMethodId() == nested.getMethodId()) {
            return true;
        }
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                if (calls(c, nested)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    public void sockJsHttpTransportMessageIsNestedInTheServerSpan() throws Exception {
        inRequest(() -> messages("xhr:springFailing", "/app/sockjs/000/abc/xhr_send", "a"));

        TraceRecord t = onlyWs();
        assertEquals("/app/sockjs", attrs(t).get("url.path"));
        assertEquals(FAILING, attrs(t).get("code.function.name"));
        assertTrue(isError(t));
        assertEquals(describe(out), 1, traces("http").size());
        TraceRecord http = traces("http").get(0);
        assertFalse(describe(out), isError(http));
        assertNull(attrs(http).get("error.type"));
        assertTrue(describe(out), calls(http, t));
    }

    @Test
    public void skippedStompFrameNeverMarksTheServerSpan() throws Exception {
        inRequest(() -> messages("xhr:stompFailing", "/app/sockjs/000/abc/xhr_send", "SEND"));

        assertEquals(describe(out), 0, ws().size());
        assertEquals(describe(out), 1, traces("http").size());
        TraceRecord http = traces("http").get(0);
        assertFalse(describe(out), isError(http));
        assertNull(attrs(http).get("error.type"));
        assertNull(attrs(http).get("code.function.name"));
    }

    @Test
    public void messagesOfSpringsWebSocketClientsAreNotTraced() {
        Map<String, Object> r = messages("client:plain", "ws://other.example/feed", "a");
        assertEquals(Arrays.asList("a"), r.get("seen"));
        messages("client:decorated", "ws://other.example/feed", "a");
        assertEquals("java.lang.IllegalArgumentException",
            messages("client:throwing", "ws://other.example/feed", "a").get("thrown"));

        assertEquals(describe(out), 0, ws().size());
    }

    @Test
    public void messagesOfSpringsJettyWebSocketClientAreNotTraced() {
        Map<String, Object> r = messages("jettyClient:plain", "ws://other.example/feed", "a");

        assertEquals(Arrays.asList("a"), r.get("seen"));
        assertEquals(describe(out), 0, ws().size());
    }

    @Test
    public void reactorNettyDataFramesAreTracedAndControlFramesAreNot() {
        Map<String, Object> r = call("frames", "/ws/echo?token=secret",
            Arrays.asList("text", "close", "binary", "ping", "continuation", "pong"));

        assertEquals(Arrays.asList("text", "binary", "continuation"), r.get("delivered"));
        List<TraceRecord> t = ws();
        assertEquals(describe(out), 3, t.size());
        for (TraceRecord x : t) {
            assertEquals("websocket", attrs(x).get("component"));
            assertEquals("/ws/echo", attrs(x).get("url.path"));
            assertFalse(isError(x));
        }
    }
}
