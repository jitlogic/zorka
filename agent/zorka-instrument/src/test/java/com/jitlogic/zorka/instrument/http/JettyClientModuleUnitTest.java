package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.eclipse.jetty.http.HttpVersion;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.io.IOException;
import java.net.ConnectException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import static org.junit.Assert.*;

/**
 * The Probes of {@code http/jetty-client} through the real submitter and guard ({@link NestedCalls}), on the
 * stand-ins of Jetty 11 ({@code org.eclipse.jetty.client.api}) and Jetty 12 ({@code org.eclipse.jetty.client},
 * {@code .transport}): sync {@code send()}, {@code send(listener)} and the per-listener completion.
 */
@RunWith(Parameterized.class)
public class JettyClientModuleUnitTest {

    private static final String APP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final String LINK = "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331";
    private static final String REDIRECTS = "org.eclipse.jetty.client.HttpRedirector.redirects";

    /** One namespace: its stand-ins and how its completion is called. */
    abstract static class Ns {
        abstract Object conversation();

        abstract void redirects(Object conversation, int n);

        /** Jetty's {@code HttpDestination.send}: an exchange of the sent request joins its conversation. */
        abstract void exchange(Object request);

        abstract Object request(Object conversation, String method, String url, Object response);

        abstract Object response(int status);

        /** A new lambda listener (capturing, so a new object each time). */
        abstract Object listener();

        abstract Object result(Object request, Object response, Throwable failure);

        abstract String requestClass();

        abstract String completeSdef();

        abstract Object[] completeArgs(Object listener, Object result);

        abstract String header(Object request, String name);

        abstract void appHeader(Object request, String name, String value);
    }

    static final class Jetty11 extends Ns {
        Object conversation() {
            return new org.eclipse.jetty.client.HttpConversation();
        }

        void redirects(Object c, int n) {
            ((org.eclipse.jetty.client.HttpConversation) c).setAttribute(REDIRECTS, n);
        }

        void exchange(Object request) {
            ((org.eclipse.jetty.client.HttpRequest) request).getConversation().getExchanges().offer(new Object());
        }

        Object request(Object c, String method, String url, Object response) {
            return new org.eclipse.jetty.client.HttpRequest((org.eclipse.jetty.client.HttpConversation) c, method, url,
                (org.eclipse.jetty.client.api.Response) response);
        }

        Object response(int status) {
            return new org.eclipse.jetty.client.HttpResponse(status, HttpVersion.HTTP_1_1);
        }

        Object listener() {
            final Object[] seen = new Object[1];
            return (org.eclipse.jetty.client.api.Response.CompleteListener) r -> seen[0] = r;
        }

        Object result(Object request, Object response, Throwable failure) {
            return new org.eclipse.jetty.client.api.Result((org.eclipse.jetty.client.api.Request) request,
                (org.eclipse.jetty.client.api.Response) response, failure);
        }

        String requestClass() {
            return "org.eclipse.jetty.client.HttpRequest";
        }

        String completeSdef() {
            return "JETTY_CLIENT_11_COMPLETE";
        }

        Object[] completeArgs(Object listener, Object result) {
            return new Object[]{new org.eclipse.jetty.client.ResponseNotifier(), listener, result};
        }

        String header(Object request, String name) {
            return ((org.eclipse.jetty.client.api.Request) request).getHeaders().get(name);
        }

        void appHeader(Object request, String name, String value) {
            ((org.eclipse.jetty.client.api.Request) request).headers(h -> h.put(name, value));
        }

        @Override
        public String toString() {
            return "Jetty 11";
        }
    }

    static final class Jetty12 extends Ns {
        Object conversation() {
            return new org.eclipse.jetty.client.transport.HttpConversation();
        }

        void redirects(Object c, int n) {
            ((org.eclipse.jetty.client.transport.HttpConversation) c).setAttribute(REDIRECTS, n);
        }

        void exchange(Object request) {
            ((org.eclipse.jetty.client.transport.HttpRequest) request).getConversation().getExchanges()
                .offer(new Object());
        }

        Object request(Object c, String method, String url, Object response) {
            return new org.eclipse.jetty.client.transport.HttpRequest(
                (org.eclipse.jetty.client.transport.HttpConversation) c, method, url,
                (org.eclipse.jetty.client.Response) response);
        }

        Object response(int status) {
            return new org.eclipse.jetty.client.transport.HttpResponse(status, HttpVersion.HTTP_2);
        }

        Object listener() {
            final Object[] seen = new Object[1];
            return (org.eclipse.jetty.client.Response.CompleteListener) r -> seen[0] = r;
        }

        Object result(Object request, Object response, Throwable failure) {
            return new org.eclipse.jetty.client.Result((org.eclipse.jetty.client.Request) request,
                (org.eclipse.jetty.client.Response) response, failure);
        }

        String requestClass() {
            return "org.eclipse.jetty.client.transport.HttpRequest";
        }

        String completeSdef() {
            return "JETTY_CLIENT_12_COMPLETE";
        }

        Object[] completeArgs(Object listener, Object result) {
            return new Object[]{listener, result};
        }

        String header(Object request, String name) {
            return ((org.eclipse.jetty.client.Request) request).getHeaders().get(name);
        }

        void appHeader(Object request, String name, String value) {
            ((org.eclipse.jetty.client.Request) request).headers(h -> h.put(name, value));
        }

        @Override
        public String toString() {
            return "Jetty 12";
        }
    }

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> namespaces() {
        return Arrays.asList(new Object[]{new Jetty11()}, new Object[]{new Jetty12()});
    }

    private final Ns ns;
    private final String version;
    private KeyedClientFixture f;

    public JettyClientModuleUnitTest(Ns ns) {
        this.ns = ns;
        this.version = ns instanceof Jetty11 ? "1.1" : "2";
    }

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... props) {
        f = new KeyedClientFixture(true, new String[]{"http", "http/jetty-client", "http/spring-client"}, props);
    }

    private Object send(Object request, NestedCalls.Body body) {
        return f.call("JETTY_CLIENT_SEND", ns.requestClass(), "send", new Object[]{request}, body);
    }

    /** {@code send(listener)} as Jetty runs it: the request's exchange joins its conversation. */
    private void sendAsync(Object request, Object listener) {
        f.call("JETTY_CLIENT_SEND_ASYNC", ns.requestClass(), "send", new Object[]{request, listener}, null);
        ns.exchange(request);
    }

    private void complete(Object listener, Object result) {
        f.call(ns.completeSdef(), "org.eclipse.jetty.client.ResponseNotifier", "notifyComplete",
            ns.completeArgs(listener, result), null);
    }

    private static void onThread(Runnable r) throws InterruptedException {
        Thread t = new Thread(r);
        t.start();
        t.join();
    }

    private TraceRecord onlyClientSpan() {
        List<TraceRecord> spans = f.clientSpans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    private TraceRecord serverSpan() {
        for (TraceRecord r : f.submitted()) {
            if ("SERVER".equals(f.attrs(r).get("span.kind"))) {
                return r;
            }
        }
        throw new AssertionError("no server span");
    }

    private static String spanId(TraceRecord span) {
        return span.getMarker().getDstate().getSpanIdHex();
    }

    /** A sync send as Jetty runs it: its own listener, completed on an I/O thread before {@code send()} returns. */
    private Object syncSend(final Object request, final int status) {
        return send(request, () -> {
            final Object listener = ns.listener();
            sendAsync(request, listener);
            final Object resp = ns.response(status);
            onThread(() -> complete(listener, ns.result(request, resp, null)));
            return resp;
        });
    }

    @Test
    public void aSyncSendIsOneClientSpan() {
        start();
        final Object req = ns.request(ns.conversation(), "GET", "http://svc:8080/delay?q=1", null);
        f.server(() -> syncSend(req, 200));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/delay", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(version, attrs.get("network.protocol.version"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(spanId(span), ns.header(req, "traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void aSyncSendOverARedirectIsOneResend() {
        start();
        final Object conv = ns.conversation();
        final Object req = ns.request(conv, "GET", "http://svc/redirect", null);
        f.server(() -> send(req, () -> {
            final Object listener = ns.listener();
            sendAsync(req, listener);
            final Object copy = ns.request(conv, "GET", "http://svc/delay", null);
            final Object resp = ns.response(200);
            onThread(() -> {
                sendAsync(copy, null);
                ns.redirects(conv, 1);
                complete(listener, ns.result(copy, resp, null));
            });
            return resp;
        }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
    }

    @Test
    public void aFailedSyncSendIsTheCausesErrorType() {
        start();
        final Object req = ns.request(ns.conversation(), "POST", "http://svc/a", null);
        f.server(() -> {
            try {
                send(req, () -> {
                    throw new ExecutionException(new ConnectException("refused"));
                });
            } catch (IllegalStateException e) {
                assertTrue(e.getCause() instanceof ExecutionException);
            }
        });

        assertEquals("java.net.ConnectException", f.attrs(onlyClientSpan()).get("error.type"));
        assertEquals(1L, f.zabbix("http.client.errors[POST,svc]"));
    }

    @Test
    public void sendWithAListenerIsOneAsyncSpanEndedByItsNotification() throws Exception {
        start();
        final Object req = ns.request(ns.conversation(), "GET", "http://svc:8080/delay", null);
        final Object listener = ns.listener();
        f.server(() -> sendAsync(req, listener));
        assertTrue(f.clientSpans().isEmpty());

        onThread(() -> complete(listener, ns.result(req, ns.response(404), null)));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/delay", attrs.get("url.full"));
        assertEquals("404", attrs.get("http.response.status_code"));
        assertEquals("404", attrs.get("error.type"));
        assertEquals(version, attrs.get("network.protocol.version"));
        assertEquals("child of the caller's Span", serverSpan().getMarker().getDstate().getSpanId(),
            span.getMarker().getDstate().getParentId());
        assertEquals(spanId(span), ns.header(req, "traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,404]"));
    }

    @Test
    public void aSecondSendWithTheOpenListenerOpensNothing() throws Exception {
        start();
        final Object conv = ns.conversation();
        final Object req = ns.request(conv, "GET", "http://svc/redirect", null);
        final Object listener = ns.listener();
        f.server(() -> sendAsync(req, listener));
        onThread(() -> {
            Object copy = ns.request(conv, "GET", "http://svc/delay", null);
            sendAsync(copy, listener);
            sendAsync(copy, null);
            ns.redirects(conv, 1);
            complete(listener, ns.result(copy, ns.response(200), null));
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    /**
     * Jetty 12.1's {@code HttpRedirector} sends the follow-up with its own (redirect-cache) listener, off the caller's
     * thread, after counting the redirect in the conversation: no Span of its own; the original call's is the one.
     */
    @Test
    public void aRedirectFollowUpWithItsOwnListenerOpensNothing() throws Exception {
        start();
        final Object conv = ns.conversation();
        final Object req = ns.request(conv, "GET", "http://svc/redirect", null);
        final Object listener = ns.listener();
        f.server(() -> sendAsync(req, listener));
        onThread(() -> {
            Object copy = ns.request(conv, "GET", "http://svc/delay", null);
            Object wrapper = ns.listener();
            ns.redirects(conv, 1);
            sendAsync(copy, wrapper);
            complete(wrapper, ns.result(copy, ns.response(200), null));
            complete(listener, ns.result(copy, ns.response(200), null));
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("http://svc/redirect", attrs.get("url.full"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    /**
     * A 401/407 challenge: Jetty's {@code AuthenticationProtocolHandler} sends a copy of the request in the same
     * conversation with its own {@code AfterAuthenticationListener}, off the caller's thread, counting no redirect:
     * no Span of its own; the original call's is the one.
     */
    @Test
    public void anAuthenticationResendWithItsOwnListenerOpensNothing() throws Exception {
        start();
        final Object conv = ns.conversation();
        final Object req = ns.request(conv, "GET", "http://svc/secured", null);
        final Object listener = ns.listener();
        f.server(() -> sendAsync(req, listener));
        onThread(() -> {
            Object copy = ns.request(conv, "GET", "http://svc/secured", null);
            Object after = ns.listener();
            sendAsync(copy, after);
            complete(after, ns.result(copy, ns.response(200), null));
            complete(listener, ns.result(copy, ns.response(200), null));
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    /** The same re-send under a sync {@code send()}: still the one Span of the call. */
    @Test
    public void anAuthenticationResendUnderASyncSendOpensNothing() {
        start();
        final Object conv = ns.conversation();
        final Object req = ns.request(conv, "GET", "http://svc/secured", null);
        f.server(() -> send(req, () -> {
            final Object listener = ns.listener();
            sendAsync(req, listener);
            final Object resp = ns.response(200);
            onThread(() -> {
                Object copy = ns.request(conv, "GET", "http://svc/secured", null);
                Object after = ns.listener();
                sendAsync(copy, after);
                complete(after, ns.result(copy, resp, null));
                complete(listener, ns.result(copy, resp, null));
            });
            return resp;
        }));

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aFailureIsTheErrorType() throws Exception {
        start();
        final Object req = ns.request(ns.conversation(), "GET", "http://svc/a", null);
        final Object listener = ns.listener();
        f.server(() -> sendAsync(req, listener));
        onThread(() -> complete(listener, ns.result(req, ns.response(0), new IOException("reset"))));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("java.io.IOException", attrs.get("error.type"));
        assertNull("no status 0", attrs.get("http.response.status_code"));
    }

    @Test
    public void anAppTraceparentIsKeptAndLinked() throws Exception {
        start();
        final Object req = ns.request(ns.conversation(), "GET", "http://svc/a", null);
        ns.appHeader(req, "traceparent", APP);
        final Object listener = ns.listener();
        f.server(() -> sendAsync(req, listener));
        onThread(() -> complete(listener, ns.result(req, ns.response(200), null)));

        assertEquals(LINK, f.attrs(onlyClientSpan()).get("zorka.links"));
        assertEquals(APP, ns.header(req, "traceparent"));
    }

    @Test
    public void anAppTraceparentOnASyncSendIsKeptAndLinked() {
        start();
        final Object req = ns.request(ns.conversation(), "GET", "http://svc/a", null);
        ns.appHeader(req, "traceparent", APP);
        f.server(() -> syncSend(req, 200));

        assertEquals(LINK, f.attrs(onlyClientSpan()).get("zorka.links"));
        assertEquals(APP, ns.header(req, "traceparent"));
    }

    @Test
    public void anAppTracestateIsKept() throws Exception {
        start();
        for (String app : new String[]{null, "app=1"}) {
            final Object req = ns.request(ns.conversation(), "GET", "http://svc/a", null);
            if (app != null) {
                ns.appHeader(req, "tracestate", app);
            }
            f.server(KeyedClientFixture.UPSTREAM, () -> syncSend(req, 200));

            assertEquals(app != null ? app : "up=1", ns.header(req, "tracestate"));
            assertNotNull(ns.header(req, "traceparent"));
        }
    }

    @Test
    public void aNotificationOfAnUnknownListenerDoesNothing() {
        start();
        Object req = ns.request(ns.conversation(), "GET", "http://svc/a", null);
        complete(ns.listener(), ns.result(req, ns.response(200), null));

        assertTrue(f.clientSpans().isEmpty());
        assertEquals(0L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void sendWithAListenerUnderSpringIsInnerAndReportsTheStatus() {
        start();
        final Object req = ns.request(ns.conversation(), "GET", "http://svc/a", null);
        final Object listener = ns.listener();
        f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.JettyClientHttpRequest",
            "execute", new Object[]{new FakeClientRequest("http://svc/a", new FakeHttpHeaders(), "GET")}, () -> {
                sendAsync(req, listener);
                complete(listener, ns.result(req, ns.response(503), null));
                return new SimpleClientHttpResponse();
            }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("503", attrs.get("http.response.status_code"));
        assertNull("Spring's request holds the context", ns.header(req, "traceparent"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aSyncSendUnderSpringIsInner() {
        start();
        final Object req = ns.request(ns.conversation(), "GET", "http://svc/a", null);
        f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.JettyClientHttpRequest",
            "execute", new Object[]{new FakeClientRequest("http://svc/a", new FakeHttpHeaders(), "GET")}, () -> {
                syncSend(req, 201);
                return new SimpleClientHttpResponse();
            }));

        assertEquals("201", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void protocolVersions() {
        assertEquals("1.1", JettyClientModule.protocolVersion(HttpVersion.HTTP_1_1));
        assertEquals("1.0", JettyClientModule.protocolVersion(HttpVersion.HTTP_1_0));
        assertEquals("2", JettyClientModule.protocolVersion(HttpVersion.HTTP_2));
        assertEquals("3", JettyClientModule.protocolVersion(HttpVersion.HTTP_3));
        assertEquals("2", JettyClientModule.protocolVersion("HTTP/2"));
        assertNull(JettyClientModule.protocolVersion(null));
    }
}
