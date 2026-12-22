package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.net.ConnectException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.*;

/**
 * The JDK {@code HttpClient} Probes of {@code http/jdk-client} through the real submitter and guard
 * ({@link NestedCalls}), on duck-typed stand-ins for {@code HttpRequestImpl}, {@code MultiExchange},
 * {@code Exchange} and {@code HttpResponseImpl} (tests compile for Java 8: no {@code java.net.http} types).
 */
public class JdkClientModuleHttpClientUnitTest {

    private static final String APP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    /** {@code java.net.http.HttpHeaders}: {@code firstValue}. */
    public static final class Headers {
        final Map<String, String> map = new LinkedHashMap<String, String>();

        public Optional<String> firstValue(String name) {
            for (Map.Entry<String, String> e : map.entrySet()) {
                if (e.getKey().equalsIgnoreCase(name)) {
                    return Optional.of(e.getValue());
                }
            }
            return Optional.empty();
        }
    }

    /** {@code HttpRequestImpl}: the user headers, and the system headers one attempt gets. */
    public static final class Request {
        final URI uri;
        final String method;
        final Headers headers = new Headers();
        final Map<String, String> system = new LinkedHashMap<String, String>();

        Request(String uri, String method) {
            this.uri = URI.create(uri);
            this.method = method;
        }

        public String method() {
            return method;
        }

        public URI uri() {
            return uri;
        }

        public Headers headers() {
            return headers;
        }

        public void setSystemHeader(String name, String value) {
            system.put(name, value);
        }
    }

    /** {@code MultiExchange}: the user request in field {@code request}. */
    public static final class MultiExchange {
        final Request request;

        MultiExchange(Request request) {
            this.request = request;
        }
    }

    /** {@code Exchange}: its {@code MultiExchange} in field {@code multi}. */
    public static final class Exchange {
        final MultiExchange multi;

        Exchange(MultiExchange multi) {
            this.multi = multi;
        }
    }

    public enum Version { HTTP_1_1, HTTP_2 }

    /** {@code HttpResponseImpl}. */
    public static final class Response {
        final int status;
        final Response previous;

        Response(int status, Response previous) {
            this.status = status;
            this.previous = previous;
        }

        public int statusCode() {
            return status;
        }

        public Version version() {
            return Version.HTTP_1_1;
        }

        public Optional<Response> previousResponse() {
            return Optional.ofNullable(previous);
        }
    }

    private KeyedClientFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... props) {
        f = new KeyedClientFixture(true, new String[]{"http", "http/jdk-client", "http/spring-client"}, props);
    }

    private Object send(Request req, NestedCalls.Body body) {
        return f.call("JDK_HTTP_CLIENT_SEND", "jdk.internal.net.http.HttpClientFacade", "send",
            new Object[]{null, req, null}, body);
    }

    private void responseAsync(MultiExchange mx) {
        f.call("JDK_HTTP_CLIENT_BEGIN", JdkClientModule.MULTI_EXCHANGE, "responseAsync", new Object[]{mx, null}, null);
    }

    /** One attempt: {@code requestFilters} (a copy of the user request), then its response and the filters. */
    private Response attempt(MultiExchange mx, Request copy, int status, Response previous, boolean last) {
        f.call("JDK_HTTP_CLIENT_INJECT", JdkClientModule.MULTI_EXCHANGE, "requestFilters", new Object[]{mx, copy},
            null);
        Response r = new Response(status, previous);
        f.call("JDK_HTTP_CLIENT_FILTERS", JdkClientModule.MULTI_EXCHANGE, "responseFilters", new Object[]{mx, null},
            () -> last ? null : copy);
        f.call("JDK_HTTP_CLIENT_RESPONSE", JdkClientModule.RESPONSE_IMPL, "<init>",
            new Object[]{r, copy, null, previous, null, new Exchange(mx)}, null);
        return r;
    }

    private Object fail(MultiExchange mx, Throwable t, boolean last) {
        return f.call("JDK_HTTP_CLIENT_FAIL", JdkClientModule.MULTI_EXCHANGE, "getExceptionalCF",
            new Object[]{mx, t}, () -> last ? new Object() : null);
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

    /** A sync send over one redirect: the attempts run on a worker thread, as in the JDK. */
    private void syncSendWithRedirect(final Request user, final Request a1, final Request a2) {
        final MultiExchange mx = new MultiExchange(user);
        send(user, () -> {
            responseAsync(mx);
            final Response[] last = new Response[1];
            onThread(() -> {
                Response r302 = attempt(mx, a1, 302, null, false);
                last[0] = attempt(mx, a2, 200, r302, true);
            });
            return last[0];
        });
    }

    @Test
    public void aSyncSendIsOneSpanThatInjectsEveryAttempt() throws Exception {
        start("tracer.propagation", "w3c");
        final Request user = new Request("http://svc:8080/redirect?x=1", "GET");
        final Request a1 = new Request("http://svc:8080/redirect?x=1", "GET");
        final Request a2 = new Request("http://svc:8080/delay", "GET");
        f.server(() -> syncSendWithRedirect(user, a1, a2));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/redirect", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("1.1", attrs.get("network.protocol.version"));
        String id = span.getMarker().getDstate().getSpanIdHex();
        assertEquals(id, a1.system.get("traceparent").split("-")[2]);
        assertEquals(a1.system, a2.system);
        assertTrue("the user request is not written", user.system.isEmpty());
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void anAppTraceparentOnASyncSendIsKeptAndLinked() throws Exception {
        start("tracer.propagation", "w3c");
        final Request user = new Request("http://svc/a", "GET");
        user.headers.map.put("traceparent", APP);
        final Request a1 = new Request("http://svc/a", "GET");
        a1.headers.map.put("traceparent", APP);
        final Request a2 = new Request("http://svc/b", "GET");
        a2.headers.map.put("traceparent", APP);
        f.server(() -> syncSendWithRedirect(user, a1, a2));

        TraceRecord span = onlyClientSpan();
        assertEquals("0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331", f.attrs(span).get("zorka.links"));
        assertNotNull("the Span keeps its own context", span.getMarker().getDstate());
        assertEquals("still a child of the caller's Span", serverSpan().getMarker().getDstate().getSpanId(),
            span.getMarker().getDstate().getParentId());
        assertTrue(a1.system.isEmpty());
        assertTrue(a2.system.isEmpty());
    }

    @Test
    public void anAppTracestateOnASyncSendIsKept() throws Exception {
        start("tracer.propagation", "w3c");
        for (String app : new String[]{null, "app=1"}) {
            final Request user = new Request("http://svc/a", "GET");
            final Request a1 = new Request("http://svc/a", "GET");
            final Request a2 = new Request("http://svc/b", "GET");
            if (app != null) {
                for (Request r : new Request[]{user, a1, a2}) {
                    r.headers.map.put("tracestate", app);
                }
            }
            f.server(KeyedClientFixture.UPSTREAM, () -> syncSendWithRedirect(user, a1, a2));

            // a system header of a name the user set would not go out: none is written
            assertEquals(app != null ? null : "up=1", a1.system.get("tracestate"));
            assertEquals(app != null ? null : "up=1", a2.system.get("tracestate"));
            assertNotNull(a1.system.get("traceparent"));
            assertNotNull(a2.system.get("traceparent"));
        }
    }

    @Test
    public void aSendUnderASpringRequestIsInnerAndReportsToIt() throws Exception {
        start();
        final Request user = new Request("http://svc/redirect", "GET");
        f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.JdkClientHttpRequest",
            "execute", new Object[]{new FakeClientRequest("http://svc/redirect", new FakeHttpHeaders(), "GET")}, () -> {
                syncSendWithRedirect(user, new Request("http://svc/redirect", "GET"),
                    new Request("http://svc/delay", "GET"));
                return new SimpleClientHttpResponse();
            }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void anAsyncSendOverARedirectIsOneAsyncSpanEndedByTheFinalResponse() throws Exception {
        start("tracer.propagation", "w3c");
        final Request user = new Request("http://svc/redirect", "GET");
        final MultiExchange mx = new MultiExchange(user);
        final Request a1 = new Request("http://svc/redirect", "GET"), a2 = new Request("http://svc/delay", "GET");
        f.server(() -> responseAsync(mx));

        final Response[] r302 = new Response[1];
        onThread(() -> r302[0] = attempt(mx, a1, 302, null, false));
        assertTrue("no end before the final response", f.clientSpans().isEmpty());
        onThread(() -> attempt(mx, a2, 200, r302[0], true));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("1.1", attrs.get("network.protocol.version"));
        assertEquals(serverSpan().getMarker().getDstate().getSpanId(), span.getMarker().getDstate().getParentId());
        String id = span.getMarker().getDstate().getSpanIdHex();
        assertEquals(id, a1.system.get("traceparent").split("-")[2]);
        assertEquals(id, a2.system.get("traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void anAsyncSendRefusedEndsAtTheFailureThatIsNotRetried() throws Exception {
        start();
        final MultiExchange mx = new MultiExchange(new Request("http://svc/a", "POST"));
        f.server(() -> responseAsync(mx));

        onThread(() -> fail(mx, new ConnectException("refused"), false));
        assertTrue("a retry follows: no end", f.clientSpans().isEmpty());
        onThread(() -> fail(mx, new ConnectException("refused"), true));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("java.net.ConnectException", attrs.get("error.type"));
        assertEquals(1L, f.zabbix("http.client.errors[POST,svc]"));
    }

    @Test
    public void protocolVersions() {
        assertEquals("1.1", JdkClientModule.protocolVersion(Version.HTTP_1_1));
        assertEquals("2", JdkClientModule.protocolVersion(Version.HTTP_2));
        assertNull(JdkClientModule.protocolVersion(null));
    }
}
