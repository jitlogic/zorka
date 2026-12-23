package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Host;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Request;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Response;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Route;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4RoutedRequest;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Host;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Request;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Response;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Message;
import com.jitlogic.zorka.instrument.http.KeyedClientFixture;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The classic clients of {@code apache/httpclient} (httpclient 4.5 {@code InternalHttpClient}, httpcomponents 5.x
 * {@code InternalHttpClient}) through the real submitter and guard ({@link NestedCalls}), on stand-ins for the
 * request, response and exec chain objects.
 */
public class HttpClientModuleClassicUnitTest {

    private static final String APP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final String LINK = "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331";

    private KeyedClientFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... props) {
        f = new KeyedClientFixture(true, new String[]{"http", "apache/httpclient", "http/spring-client", "libs/springws"}, props);
    }

    /** A client call of version 4 or 5: the begin point, then the attempts (a body). */
    private abstract class Version {
        final String name;

        Version(String name) {
            this.name = name;
        }

        abstract Object request(String uri);

        abstract Object host();

        abstract Object response(int status);

        abstract Object doExecute(Object host, Object req, NestedCalls.Body body);

        /** One attempt sending {@code req}, the request argument of {@code MainClientExec#execute}. */
        Object attempt(Object req, int status) {
            return attempt(null, req, status);
        }

        /** {@link #attempt(Object, int)} to a target: the route of httpclient 4.x (5.x has it in the request). */
        abstract Object attempt(Hc4Host target, Object req, int status);

        Object attempt(int status) {
            return attempt(null, status);
        }

        Object attemptThrowing(Throwable t) {
            return null;
        }

        Object call(String uri, int... statuses) {
            return doExecute(host(), request(uri), () -> {
                Object last = null;
                for (int st : statuses) {
                    last = attempt(st);
                }
                return last;
            });
        }
    }

    private final Version hc4 = new Hc4("hc4");

    private class Hc4 extends Version {
        Hc4(String name) {
            super(name);
        }

        @Override
        Object request(String uri) {
            return new Hc4Request("GET", uri);
        }

        @Override
        Object host() {
            return new Hc4Host("http", "svc", 8080);
        }

        @Override
        Object response(int status) {
            return new Hc4Response(status);
        }

        @Override
        Object doExecute(Object host, Object req, NestedCalls.Body body) {
            return f.call("APACHE_HTTPCLIENT_4_DO_EXECUTE", "org.apache.http.impl.client.InternalHttpClient",
                "doExecute", new Object[]{null, host, req, null}, body);
        }

        @Override
        Object attempt(Hc4Host target, Object req, int status) {
            return f.call("APACHE_HTTPCLIENT_4_ATTEMPT", "org.apache.http.impl.execchain.MainClientExec", "execute",
                new Object[]{null, route(target), req, null, null}, () -> response(status));
        }

        Hc4Route route(Hc4Host target) {
            return target != null ? new Hc4Route(target) : null;
        }
    }

    /** httpclient 4.x {@code DefaultHttpClient}: no exec chain, its request director makes the attempts. */
    private final Version hc4Director = new Hc4("hc4 director") {
        @Override
        Object attempt(Hc4Host target, Object req, int status) {
            return f.call("APACHE_HTTPCLIENT_4_DIRECTOR_ATTEMPT", "org.apache.http.impl.client.DefaultRequestDirector",
                "tryExecute", new Object[]{null, new Hc4RoutedRequest(req, route(target)), null}, () -> response(status));
        }
    };

    private final Version hc5 = new Version("hc5") {
        @Override
        Object request(String uri) {
            if (uri.startsWith("http")) {
                String rest = uri.substring(uri.indexOf("://") + 3);
                int slash = rest.indexOf('/');
                return new Hc5Request("GET", uri.substring(0, uri.indexOf(':')), rest.substring(0, slash),
                    rest.substring(slash));
            }
            return new Hc5Request("GET", null, null, uri);
        }

        @Override
        Object host() {
            return new Hc5Host("http", "svc", 8080);
        }

        @Override
        Object response(int status) {
            return new Hc5Response(status, "HTTP/1.1");
        }

        @Override
        Object doExecute(Object host, Object req, NestedCalls.Body body) {
            return f.call("APACHE_HTTPCLIENT_5_DO_EXECUTE", "org.apache.hc.client5.http.impl.classic.InternalHttpClient",
                "doExecute", new Object[]{null, host, req, null}, body);
        }

        @Override
        Object attempt(Hc4Host target, Object req, int status) {
            return f.call("APACHE_HTTPCLIENT_5_ATTEMPT", "org.apache.hc.client5.http.impl.classic.MainClientExec",
                "execute", new Object[]{null, req, null, null}, () -> response(status));
        }
    };

    private Version[] versions() {
        return new Version[]{hc4, hc5};
    }

    /** Every classic attempt Probe that has the request of the attempt. */
    private Version[] attemptProbes() {
        return new Version[]{hc4, hc5, hc4Director};
    }

    private TraceRecord onlyClientSpan() {
        List<TraceRecord> spans = f.clientSpans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    /** A Spring WS call: an outer begin point that holds no request headers. */
    private void soapCall(NestedCalls.Body body) {
        f.server(() -> f.call("SPRING_WS_CLIENT", "org.springframework.ws.client.core.WebServiceTemplate",
            "sendAndReceive", new Object[]{null, "http://svc:8080/ws", null, null}, body));
    }

    @Test
    public void aStandaloneCallIsOneClientSpanWithTheFinalStatus() {
        for (Version v : versions()) {
            start();
            f.server(() -> v.call("/orders?x=secret", 200));

            Map<String, Object> attrs = f.attrs(onlyClientSpan());
            assertEquals(v.name, "http://svc:8080/orders", attrs.get("url.full"));
            assertEquals(v.name, "GET", attrs.get("http.request.method"));
            assertEquals(v.name, "svc", attrs.get("server.address"));
            assertEquals(v.name, 8080, ((Number) attrs.get("server.port")).intValue());
            assertEquals(v.name, "200", attrs.get("http.response.status_code"));
            assertEquals(v.name, "CLIENT", attrs.get("span.kind"));
            assertNull(v.name, attrs.get("http.request.resend_count"));
            assertEquals(v.name, 1L, f.zabbix("http.client.calls[GET,svc,200]"));
            f.close();
            f = null;
        }
    }

    @Test
    public void anAbsoluteUriNeedsNoTarget() {
        start();
        f.server(() -> hc4.doExecute(null, new Hc4Request("GET", "https://other.example.org/a?q=1"), () -> hc4.attempt(200)));
        f.server(() -> hc5.doExecute(null, hc5.request("https://other.example.org/b?q=1"), () -> hc5.attempt(200)));

        List<TraceRecord> spans = f.clientSpans();
        assertEquals(2, spans.size());
        assertEquals("https://other.example.org/a", f.attrs(spans.get(0)).get("url.full"));
        assertEquals("other.example.org", f.attrs(spans.get(0)).get("server.address"));
        assertEquals(443, ((Number) f.attrs(spans.get(0)).get("server.port")).intValue());
        assertEquals("https://other.example.org/b", f.attrs(spans.get(1)).get("url.full"));
    }

    @Test
    public void twoAttemptsGiveAResendCountOfOne() {
        for (Version v : versions()) {
            start();
            f.server(() -> v.call("/redirect", 302, 200));

            Map<String, Object> attrs = f.attrs(onlyClientSpan());
            assertEquals(v.name, 1, attrs.get("http.request.resend_count"));
            assertEquals(v.name, "200", attrs.get("http.response.status_code"));
            assertEquals(v.name, 1L, f.zabbix("http.client.calls[]"));
            f.close();
            f = null;
        }
    }

    @Test
    public void underAnOuterClientBeginPointTheOuterSpanGetsStatusAndResendCount() {
        for (Version v : versions()) {
            start();
            f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.HttpComponentsClientHttpRequest",
                "execute", new Object[]{new FakeClientRequest("http://svc:8080/redirect", new FakeHttpHeaders(), "GET")},
                () -> {
                    v.call("/redirect", 302, 200);
                    return new SimpleClientHttpResponse();
                }));

            Map<String, Object> attrs = f.attrs(onlyClientSpan());
            assertEquals(v.name, "200", attrs.get("http.response.status_code"));
            assertEquals(v.name, 1, attrs.get("http.request.resend_count"));
            assertEquals(v.name, 1L, f.zabbix("http.client.calls[]"));
            assertEquals(v.name, 1, f.calls.spans().stream().filter(s -> "SPRING_WEB_HTTP_CLIENT".equals(s.sdef)).count());
            assertEquals(v.name, 0, f.calls.spans().stream().filter(s -> s.sdef.startsWith("APACHE_")).count());
            f.close();
            f = null;
        }
    }

    @Test
    public void underAnOuterRequestWithoutHeadersAndUrlEachAttemptInjectsAndTheFirstGivesTheUrl() {
        for (Version v : attemptProbes()) {
            final Object[] reqs = v == hc5
                ? new Object[]{new Hc5Request("POST", "http", "svc:8080", "/v1/a?k=1"), new Hc5Request("GET", "http", "other", "/b")}
                : new Object[]{new Hc4Request("POST", "/v1/a?k=1"), new Hc4Request("GET", "/b")};
            f = new KeyedClientFixture(true, new String[]{"http", "apache/httpclient", "test/http-ext"},
                new String[0]);
            f.server(() -> f.bare(() -> {
                v.attempt(new Hc4Host("http", "svc", 8080), reqs[0], 302);
                return v.attempt(new Hc4Host("http", "other", 80), reqs[1], 200);
            }));

            TraceRecord span = onlyClientSpan();
            Map<String, Object> attrs = f.attrs(span);
            assertEquals(v.name, "http://svc:8080/v1/a", attrs.get("url.full"));
            assertEquals(v.name, "svc", attrs.get("server.address"));
            assertEquals(v.name, 8080, attrs.get("server.port"));
            assertEquals(v.name, "POST", attrs.get("http.request.method"));
            assertEquals(v.name, "200", attrs.get("http.response.status_code"));
            assertEquals(v.name, 1, attrs.get("http.request.resend_count"));
            for (Object r : reqs) {
                assertEquals(v.name, 1, ((Message) r).headers.size());
                assertEquals(v.name, span.getMarker().getDstate().getSpanIdHex(),
                    ((Message) r).value("traceparent").split("-")[2]);
            }
            f.close();
            f = null;
        }
    }

    @Test
    public void theDefaultPortTheRouteFillsInIsNotInTheUrl() {
        for (Version v : new Version[]{hc4, hc4Director}) {
            for (String uri : new String[]{"/v1/a", "https://svc/v1/a"}) {
                f = new KeyedClientFixture(true, new String[]{"http", "apache/httpclient", "test/http-ext"},
                    new String[0]);
                f.server(() -> f.bare(() -> v.attempt(new Hc4Host("https", "svc", -1), new Hc4Request("GET", uri), 200)));

                Map<String, Object> attrs = f.attrs(onlyClientSpan());
                assertEquals(v.name, "https://svc/v1/a", attrs.get("url.full"));
                assertEquals(v.name, "svc", attrs.get("server.address"));
                assertEquals(v.name, 443, attrs.get("server.port"));
                f.close();
                f = null;
            }
        }
    }

    /** HttpClient 5 connects ({@code ConnectExec}) before {@code MainClientExec}: a refused connection has no attempt. */
    @Test
    public void aConnectFailureUnderAnOuterRequestWithoutUrlIsAFailedCall() {
        for (Version v : versions()) {
            f = new KeyedClientFixture(true, new String[]{"http", "apache/httpclient", "test/http-ext"},
                new String[0]);
            try {
                f.bare(() -> v.doExecute(v.host(), v.request("/v1/a"), () -> {
                    throw new java.net.ConnectException("refused");
                }));
                fail(v.name + ": the exception was swallowed");
            } catch (IllegalStateException e) {
                assertTrue(v.name, e.getCause() instanceof java.net.ConnectException);
            }
            assertEquals(v.name, 1L, f.zabbix("http.client.errors[]"));
            assertEquals(v.name, 1L, f.zabbix("http.client.calls[]"));
            f.close();
            f = null;
        }
    }

    @Test
    public void theTraceContextGoesIntoTheCallersRequestOnce() {
        for (Version v : versions()) {
            start();
            final Object req = v.request("/a");
            f.server(() -> v.doExecute(v.host(), req, () -> {
                v.attempt(302);
                return v.attempt(200);
            }));

            TraceRecord span = onlyClientSpan();
            Message m = (Message) req;
            assertEquals(v.name, 1, m.headers.stream().filter(h -> h.getName().equalsIgnoreCase("traceparent")).count());
            assertEquals(v.name, span.getMarker().getDstate().getSpanIdHex(), m.value("traceparent").split("-")[2]);
            f.close();
            f = null;
        }
    }

    @Test
    public void aPresetTraceparentIsKeptAndLinked() {
        for (Version v : versions()) {
            start();
            final Object req = v.request("/a");
            ((Message) req).header("traceparent", APP);
            f.server(() -> v.doExecute(v.host(), req, () -> v.attempt(200)));

            Map<String, Object> attrs = f.attrs(onlyClientSpan());
            assertEquals(v.name, 1, ((Message) req).headers.size());
            assertEquals(v.name, APP, ((Message) req).value("traceparent"));
            assertEquals(v.name, LINK, attrs.get("zorka.links"));
            f.close();
            f = null;
        }
    }

    @Test
    public void underAnOuterBeginPointWithoutHeadersTheAttemptGetsTheContext() {
        for (Version v : attemptProbes()) {
            start();
            final Message sent = (Message) v.request("/ws");
            soapCall(() -> v.doExecute(v.host(), v.request("/ws"), () -> v.attempt(sent, 200)));

            TraceRecord span = onlyClientSpan();
            assertEquals(v.name, 1, sent.headers.stream()
                .filter(h -> h.getName().equalsIgnoreCase("traceparent")).count());
            assertEquals(v.name, span.getMarker().getDstate().getSpanIdHex(), sent.value("traceparent").split("-")[2]);
            assertEquals(v.name, "200", f.attrs(span).get("http.response.status_code"));
            assertNull(v.name, f.attrs(span).get("zorka.links"));
            f.close();
            f = null;
        }
    }

    @Test
    public void underAnOuterBeginPointWithoutHeadersEveryAttemptCarriesTheSameContext() {
        for (Version v : attemptProbes()) {
            start();
            // each hop sends a request object of its own, without the context of the one before
            final Message first = (Message) v.request("/redirect");
            final Message second = (Message) v.request("/a");
            soapCall(() -> v.doExecute(v.host(), v.request("/redirect"), () -> {
                v.attempt(first, 302);
                return v.attempt(second, 200);
            }));

            assertNotNull(v.name, first.value("traceparent"));
            assertEquals(v.name, first.value("traceparent"), second.value("traceparent"));
            assertNull(v.name, f.attrs(onlyClientSpan()).get("zorka.links"));
            f.close();
            f = null;
        }
    }

    @Test
    public void underAnOuterBeginPointWithoutHeadersAPresetTraceparentIsKeptAndLinked() {
        for (Version v : attemptProbes()) {
            start();
            // each hop sends a request object of its own, with the application's context
            final Message first = (Message) v.request("/redirect");
            final Message second = (Message) v.request("/a");
            first.header("traceparent", APP);
            second.header("traceparent", APP);
            soapCall(() -> v.doExecute(v.host(), v.request("/redirect"), () -> {
                v.attempt(first, 302);
                return v.attempt(second, 200);
            }));

            for (Message sent : new Message[]{first, second}) {
                assertEquals(v.name, 1, sent.headers.size());
                assertEquals(v.name, APP, sent.value("traceparent"));
            }
            assertEquals(v.name, LINK, f.attrs(onlyClientSpan()).get("zorka.links"));
            f.close();
            f = null;
        }
    }

    @Test
    public void theAttemptAddsNoSecondContextToAStandaloneCall() {
        for (Version v : versions()) {
            start();
            final Message caller = (Message) v.request("/a");
            final Message bare = (Message) v.request("/a");
            f.server(() -> v.doExecute(v.host(), caller, () -> v.attempt(bare, 200)));

            assertEquals(v.name, 1, caller.headers.stream()
                .filter(h -> h.getName().equalsIgnoreCase("traceparent")).count());
            assertTrue(v.name, bare.headers.isEmpty());
            assertNull(v.name, f.attrs(onlyClientSpan()).get("zorka.links"));
            f.close();
            f = null;
        }
    }

    @Test
    public void theAttemptAddsNoSecondContextUnderAnOuterBeginPointWithHeaders() {
        for (Version v : versions()) {
            start();
            final FakeHttpHeaders headers = new FakeHttpHeaders();
            final Message bare = (Message) v.request("/a");
            f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.HttpComponentsClientHttpRequest",
                "execute", new Object[]{new FakeClientRequest("http://svc:8080/a", headers, "GET")}, () -> {
                    v.doExecute(v.host(), v.request("/a"), () -> v.attempt(bare, 200));
                    return new SimpleClientHttpResponse();
                }));

            assertNotNull(v.name, headers.getFirst("traceparent"));
            assertTrue(v.name, bare.headers.isEmpty());
            assertNull(v.name, f.attrs(onlyClientSpan()).get("zorka.links"));
            f.close();
            f = null;
        }
    }

    /**
     * HttpClient 4.1 and 4.2: {@code DefaultHttpClient} is no {@code CloseableHttpClient}, so its director runs without
     * a client request, and there is nothing to tell the attempt's method and address by.
     */
    @Test
    public void aDirectorAttemptOutsideAClientRequestIsNotTraced() {
        start();
        final Message sent = (Message) hc4Director.request("/a");
        f.server(() -> hc4Director.attempt(sent, 200));

        assertEquals("[]", f.clientSpans().toString());
        assertTrue(sent.headers.toString(), sent.headers.isEmpty());
    }

    @Test
    public void aPresetTracestateIsKept() {
        for (Version v : versions()) {
            start();
            for (String app : new String[]{null, "app=1"}) {
                final Object req = v.request("/a");
                if (app != null) {
                    ((Message) req).header("tracestate", app);
                }
                f.server(KeyedClientFixture.UPSTREAM, () -> v.doExecute(v.host(), req, () -> v.attempt(200)));

                assertEquals(v.name, app != null ? app : "up=1", ((Message) req).value("tracestate"));
                assertNotNull(v.name, ((Message) req).value("traceparent"));
            }
            f.close();
            f = null;
        }
    }

    @Test
    public void aStatusOf404IsTheErrorType() {
        for (Version v : versions()) {
            start();
            f.server(() -> v.call("/missing", 404));

            Map<String, Object> attrs = f.attrs(onlyClientSpan());
            assertEquals(v.name, "404", attrs.get("error.type"));
            assertEquals(v.name, 1L, f.zabbix("http.client.errors[GET,svc,404]"));
            f.close();
            f = null;
        }
    }

    @Test
    public void anIoExceptionIsTheErrorTypeAndIsRethrown() {
        for (Version v : versions()) {
            start();
            final IOException boom = new IOException("refused");
            try {
                f.server(() -> v.doExecute(v.host(), v.request("/a"), () -> {
                    throw boom;
                }));
                fail(v.name);
            } catch (RuntimeException | Error e) {
                assertSame(v.name, boom, e.getCause() != null ? e.getCause() : e);
            }

            Map<String, Object> attrs = f.attrs(onlyClientSpan());
            assertEquals(v.name, "java.io.IOException", attrs.get("error.type"));
            assertEquals(v.name, "refused", attrs.get("exception.message"));
            f.close();
            f = null;
        }
    }

    @Test
    public void hc5ReportsTheProtocolVersionOfTheAttempt() {
        start();
        f.server(() -> hc5.call("/a", 200));

        assertEquals("1.1", f.attrs(onlyClientSpan()).get("network.protocol.version"));
    }

    @Test
    public void configuredRequestAndResponseHeadersAreCopiedByName() {
        for (Version v : versions()) {
            start("http.headers", "yes", "http.headers.include", "accept,content-type,authorization");
            final Object req = v.request("/a");
            ((Message) req).header("Accept", "text/html").header("Authorization", "Bearer SECRET");
            f.server(() -> v.doExecute(v.host(), req, () -> {
                Message resp = (Message) v.response(200);
                resp.header("Content-Type", "text/plain");
                return f.call(v == hc4 ? "APACHE_HTTPCLIENT_4_ATTEMPT" : "APACHE_HTTPCLIENT_5_ATTEMPT",
                    "x.MainClientExec", "execute", new Object[]{null, null, null, null, null}, () -> resp);
            }));

            Map<String, Object> attrs = f.attrs(onlyClientSpan());
            assertEquals(v.name, "text/html", attrs.get("http.request.header.accept"));
            assertEquals(v.name, "text/plain", attrs.get("http.response.header.content-type"));
            assertNull(v.name, attrs.get("http.request.header.authorization"));
            for (String k : attrs.keySet()) {
                assertFalse(k, k.startsWith("http.header.in.") || k.startsWith("http.header.out."));
            }
            f.close();
            f = null;
        }
    }

    @Test
    public void aRequestThatCannotBeWrittenIsSentWithoutContext() {
        start();
        final Hc4Request req = (Hc4Request) hc4.request("/a");
        req.readOnly();
        f.server(() -> hc4.doExecute(hc4.host(), req, () -> hc4.attempt(200)));

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertTrue(req.headers.isEmpty());
    }
}
