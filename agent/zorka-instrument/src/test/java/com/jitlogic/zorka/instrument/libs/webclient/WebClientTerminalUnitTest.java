package com.jitlogic.zorka.instrument.libs.webclient;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.libs.WebClientModule;
import org.junit.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import static org.junit.Assert.*;

/**
 * Terminal events of the WebClient Span, the first one wins: the response head, an error before or after the
 * connection, a cancel; and the link of Reactor Netty's request to the {@code ClientRequest} until the end.
 */
public class WebClientTerminalUnitTest extends WebClientTestBase {

    @Test
    public void anInterimResponseAndChunksBeforeTheHeadAreNoEnd() {
        start();
        final Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        attempt(flow);
        onLoop(() -> call("respond", flow, 100, "HTTP/1.1", null));
        onLoop(() -> call("chunk", flow));
        assertTrue(describe(out), spans("CLIENT").isEmpty());

        onLoop(() -> call("respond", flow, 503, "HTTP/2.0", null));
        onLoop(() -> call("chunk", flow));

        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals("503", a.get("http.response.status_code"));
        assertEquals("2", a.get("network.protocol.version"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void theResponseHeadEndsTheSpanAndTheBodyChangesNothing() {
        start();
        final Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        attempt(flow);
        respond(flow, 503);
        onLoop(() -> call("chunk", flow));
        cancel(flow, "dispose");

        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals("503", a.get("http.response.status_code"));
        assertEquals("503", a.get("error.type"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void anErrorBeforeTheConnectionEndsTheSpanThroughWrapException() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc:1/a", null);
        fail(flow, new ConnectException("Connection refused"));

        assertNotNull("the error reached the subscriber", flow.get("error"));
        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals("java.net.ConnectException", a.get("error.type"));
        assertEquals("Connection refused", a.get("exception.message"));
        assertNull(a.get("http.response.status_code"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void anErrorAfterTheConnectionEndsTheSpan() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        attempt(flow);
        fail(flow, new IOException("Connection closed prematurely"));

        assertEquals("java.io.IOException", attrs(onlyClientSpan()).get("error.type"));
        assertEquals(1L, clientCalls(""));
    }

    @Test
    public void aRetriedResetIsNoEnd() {
        start();
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        attempt(flow);
        onLoop(() -> call("retrying", flow));
        cancel(flow, "dispose");
        fail(flow, new IOException("Connection reset"));
        attempt(flow);
        respond(flow, 200);

        Map<String, Object> a = attrs(onlyClientSpan());
        assertEquals("200", a.get("http.response.status_code"));
        assertEquals(1, a.get("http.request.resend_count"));
    }

    @Test
    public void aCancelEndsTheSpanWithCancellationException() {
        for (String how : new String[]{"cancel", "dispose"}) {
            start();
            Map<String, Object> flow = webClient("GET", "http://svc/a", null);
            attempt(flow);
            cancel(flow, how);
            respond(flow, 200);

            Map<String, Object> a = attrs(onlyClientSpan());
            assertEquals(how, "java.util.concurrent.CancellationException", a.get("error.type"));
            assertNull(how, a.get("http.response.status_code"));
            assertEquals(1L, clientCalls(""));
            out.clear();
            f.close();
            f = null;
        }
    }

    @Test
    public void theNativeRequestNamesItsClientRequestUntilTheEnd() {
        start();
        WebClientModule m = f.module(WebClientModule.class);
        Map<String, Object> flow = webClient("GET", "http://svc/a", null);
        attempt(flow);
        Object ops = flow.get("ops");

        assertSame(flow.get("request"), m.clientRequestOf(ops));
        respond(flow, 200);
        assertNull(m.clientRequestOf(ops));
        assertNull(m.clientRequestOf(null));
        assertNull(m.clientRequestOf(new Object()));
    }

    @Test
    public void aDirectRequestHasNoClientRequest() {
        start();
        WebClientModule m = f.module(WebClientModule.class);
        Map<String, Object> flow = direct("GET", "http://svc/a", null);
        attempt(flow);

        assertNull(m.clientRequestOf(flow.get("ops")));
    }

    @Test
    public void aResponseRacingACancelEndsTheSpanOnce() throws Exception {
        start();
        int n = 1000;
        for (int i = 0; i < n; i++) {
            final Map<String, Object> flow = webClient("GET", "http://svc/a", null);
            attempt(flow);
            final CountDownLatch go = new CountDownLatch(1);
            final String how = i % 2 == 0 ? "cancel" : "dispose";
            Thread a = new Thread(() -> {
                await(go);
                call("respond", flow, 200, "HTTP/1.1", null);
            });
            Thread b = new Thread(() -> {
                await(go);
                call("cancel", flow, how);
            });
            a.start();
            b.start();
            go.countDown();
            a.join();
            b.join();
        }

        assertEquals(n, clientSpans().size());
        assertEquals((long) n, clientCalls(""));
        for (TraceRecord r : clientSpans()) {
            Map<String, Object> a = attrs(r);
            assertTrue(a.toString(), a.get("http.response.status_code") != null ^ a.get("error.type") != null);
        }
    }

    private static void await(CountDownLatch l) {
        try {
            l.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
