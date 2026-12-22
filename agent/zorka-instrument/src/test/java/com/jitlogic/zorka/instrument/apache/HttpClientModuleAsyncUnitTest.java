package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.CodeDto;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Future;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Handler;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Host;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4MinimalHandler;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Producer;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Request;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc4Response;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5ExchangeHandler;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Host;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Producer;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Request;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Response;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Scope;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.MinimalCallback;
import com.jitlogic.zorka.instrument.http.KeyedClientFixture;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The async clients of {@code apache/httpclient} (httpcomponents 5.x {@code InternalHttpAsyncClient}, HttpAsyncClient
 * 4.x) through the real submitter and guard ({@link NestedCalls}): a begin on the caller thread, attempts and the
 * future's end on other threads.
 */
public class HttpClientModuleAsyncUnitTest {

    private static final String APP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final String LINK = "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331";
    private static final String CLIENT5 = "org.apache.hc.client5.http.impl.async.InternalHttpAsyncClient";
    private static final String EXEC5 = "org.apache.hc.client5.http.impl.async.HttpAsyncMainClientExec";
    private static final String FUTURE5 = "org.apache.hc.core5.concurrent.BasicFuture";

    private KeyedClientFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... props) {
        f = new KeyedClientFixture(true, new String[]{"http", "apache/httpclient", "http/spring-client"}, props);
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
        throw new AssertionError("no server span in " + f.submitted());
    }

    // httpcomponents 5.x

    private Hc5Request req5(String path) {
        return new Hc5Request("GET", "http", "svc:8080", path);
    }

    private Hc5Scope scope5(Hc5Request orig, Future future) {
        return new Hc5Scope(orig, future, new Hc5Host("http", "svc", 8080));
    }

    /** {@code executeImmediate} of the client: the caller's thread, before any I/O. */
    private void begin5(Hc5Scope scope, NestedCalls.Body inside) {
        f.call("APACHE_HTTPCLIENT_5_ASYNC_BEGIN", "org.apache.hc.client5.http.impl.async.InternalAbstractHttpAsyncClient",
            "executeImmediate", new Object[]{null, null, null, scope, null, null}, inside);
    }

    /** One hop on the wire: the request (a copy) and the scope. */
    private void attempt5(Hc5Scope scope, Hc5Request hop) {
        f.call("APACHE_HTTPCLIENT_5_ASYNC_ATTEMPT", EXEC5, "execute", new Object[]{null, hop, null, scope, null, null},
            null);
    }

    private boolean completed(String sdef, Object future, Object result, boolean settles) {
        return Boolean.TRUE.equals(f.call(sdef, FUTURE5, "completed", new Object[]{future, result}, () -> settles));
    }

    private boolean completed5(Object future, Object result) {
        return completed("APACHE_HTTPCORE_5_FUTURE_COMPLETED", future, result, true);
    }

    private boolean failed5(Object future, Exception ex, boolean settles) {
        return Boolean.TRUE.equals(f.call("APACHE_HTTPCORE_5_FUTURE_FAILED", FUTURE5, "failed",
            new Object[]{future, ex}, () -> settles));
    }

    private boolean cancel5(Object future, boolean settles) {
        return Boolean.TRUE.equals(f.call("APACHE_HTTPCORE_5_FUTURE_CANCEL", FUTURE5, "cancel",
            new Object[]{future, true}, () -> settles));
    }

    @Test
    public void hc5BeginAttemptAndCompletionOnThreeThreadsAreOneAsyncChildSpan() throws Exception {
        start();
        final Future future = new Future();
        final Hc5Request orig = req5("/delay?q=secret");
        final Hc5Scope scope = scope5(orig, future);
        f.server(() -> begin5(scope, null));
        assertTrue("open until the future ends", f.clientSpans().isEmpty());
        onThread(() -> attempt5(scope, req5("/delay?q=secret")));
        onThread(() -> completed5(future, new Hc5Response(200, "HTTP/1.1")));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/delay", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("1.1", attrs.get("network.protocol.version"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals("child of the begin thread's Span", serverSpan().getMarker().getDstate().getSpanId(),
            span.getMarker().getDstate().getParentId());
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void hc5CompletionBeforeTheBeginReturnsStillEndsTheSpan() {
        start();
        final Future future = new Future();
        final Hc5Scope scope = scope5(req5("/a"), future);
        f.server(() -> begin5(scope, () -> {
            completed5(future, new Hc5Response(204, "HTTP/1.1"));
            return null;
        }));

        assertEquals("204", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void hc5AFutureOfAnotherKindCompletedInsideTheBeginOpensNothingAndCountsNothing() {
        start();
        final Future future = new Future();
        final Future lease = new Future();
        final Hc5Scope scope = scope5(req5("/a"), future);
        f.server(() -> {
            begin5(scope, () -> {
                completed5(lease, "a pool entry");
                failed5(lease, new IOException("no"), true);
                cancel5(lease, true);
                return null;
            });
            completed5(future, new Hc5Response(200, "HTTP/1.1"));
        });

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void hc5ARedirectIsOneResendAndTheSecondHopIsNotInjectedAgain() throws Exception {
        start();
        final Future future = new Future();
        final Hc5Request orig = req5("/redirect");
        final Hc5Scope scope = scope5(orig, future);
        final Hc5Request hop1 = req5("/redirect");
        final Hc5Request hop2 = req5("/delay");
        f.server(() -> begin5(scope, null));
        onThread(() -> {
            attempt5(scope, hop1);
            // the redirect hop is copied from the original, which holds the context the begin wrote
            hop2.header("traceparent", orig.value("traceparent"));
            attempt5(scope, hop2);
            completed5(future, new Hc5Response(200, "HTTP/1.1"));
        });

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertNull("the span's own context is no link", attrs.get("zorka.links"));
        String spanId = span.getMarker().getDstate().getSpanIdHex();
        assertEquals(spanId, orig.value("traceparent").split("-")[2]);
        assertEquals("the first hop's copy (made before the begin) gets the context", spanId,
            hop1.value("traceparent").split("-")[2]);
        assertEquals(1, hop1.headers.size());
        assertEquals(1, hop2.headers.size());
    }

    @Test
    public void hc5APresetTraceparentIsKeptAndLinkedOnce() throws Exception {
        start();
        final Future future = new Future();
        final Hc5Request orig = req5("/a");
        orig.header("traceparent", APP);
        final Hc5Request hop = req5("/a");
        hop.header("traceparent", APP);
        final Hc5Scope scope = scope5(orig, future);
        f.server(() -> begin5(scope, null));
        onThread(() -> {
            attempt5(scope, hop);
            completed5(future, new Hc5Response(200, "HTTP/1.1"));
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals(LINK, attrs.get("zorka.links"));
        assertEquals(1, orig.headers.size());
        assertEquals(APP, orig.value("traceparent"));
        assertEquals(1, hop.headers.size());
        assertEquals(APP, hop.value("traceparent"));
    }

    @Test
    public void hc5APresetTracestateIsKept() throws Exception {
        start();
        for (String app : new String[]{null, "app=1"}) {
            final Future future = new Future();
            final Hc5Request orig = req5("/a");
            final Hc5Request hop = req5("/a");
            if (app != null) {
                orig.header("tracestate", app);
                hop.header("tracestate", app);
            }
            final Hc5Scope scope = scope5(orig, future);
            f.server(KeyedClientFixture.UPSTREAM, () -> begin5(scope, null));
            onThread(() -> {
                attempt5(scope, hop);
                completed5(future, new Hc5Response(200, "HTTP/1.1"));
            });

            for (Hc5Request req : new Hc5Request[]{orig, hop}) {
                assertEquals(app != null ? app : "up=1", req.value("tracestate"));
                assertNotNull(req.value("traceparent"));
            }
        }
    }

    @Test
    public void hc5AFailureIsTheErrorType() throws Exception {
        start();
        final Future future = new Future();
        final Hc5Scope scope = scope5(req5("/a"), future);
        f.server(() -> begin5(scope, null));
        onThread(() -> failed5(future, new IOException("refused"), true));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("java.io.IOException", attrs.get("error.type"));
        assertEquals("refused", attrs.get("exception.message"));
        assertEquals(1L, f.zabbix("http.client.errors[GET,svc]"));
    }

    @Test
    public void hc5ACancelledFutureEndsWithACancellationException() throws Exception {
        start();
        final Future future = new Future();
        final Hc5Scope scope = scope5(req5("/a"), future);
        f.server(() -> begin5(scope, null));
        onThread(() -> cancel5(future, true));

        assertEquals("java.util.concurrent.CancellationException", f.attrs(onlyClientSpan()).get("error.type"));
    }

    @Test
    public void hc5ACallThatDidNotSettleTheFutureChangesNothing() throws Exception {
        start();
        final Future future = new Future();
        final Hc5Scope scope = scope5(req5("/a"), future);
        f.server(() -> begin5(scope, null));
        onThread(() -> {
            assertFalse(completed("APACHE_HTTPCORE_5_FUTURE_COMPLETED", future, new Hc5Response(500, "HTTP/1.1"), false));
            assertFalse(failed5(future, new IOException("late"), false));
            assertFalse(cancel5(future, false));
        });
        assertTrue(f.clientSpans().isEmpty());
        onThread(() -> completed5(future, new Hc5Response(200, "HTTP/1.1")));

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void hc5AMessageResultGivesItsHeadStatusAndAnUnknownShapeNoStatus() throws Exception {
        start();
        final Future a = new Future(), b = new Future();
        f.server(() -> {
            begin5(scope5(req5("/a"), a), null);
            begin5(scope5(req5("/b"), b), null);
        });
        onThread(() -> {
            completed5(a, new org.apache.hc.core5.http.Message(new Hc5Response(201, "HTTP/2.0")));
            completed5(b, "just a body");
        });

        List<TraceRecord> spans = f.clientSpans();
        assertEquals(2, spans.size());
        Map<String, Object> first = f.attrs(spans.get(0)), second = f.attrs(spans.get(1));
        Map<String, Object> viaMessage = "201".equals(first.get("http.response.status_code")) ? first : second;
        Map<String, Object> unknown = viaMessage == first ? second : first;
        assertEquals("2", viaMessage.get("network.protocol.version"));
        assertNull(unknown.get("http.response.status_code"));
        assertNull(unknown.get("error.type"));
    }

    @Test
    public void hc5AResultThatIsNoResponseGivesNoStatusEvenWithACode() throws Exception {
        start();
        final Future a = new Future(), b = new Future();
        f.server(() -> {
            begin5(scope5(req5("/a"), a), null);
            begin5(scope5(req5("/b"), b), null);
        });
        onThread(() -> {
            Map<String, Object> json = new HashMap<String, Object>();
            json.put("code", 500);
            json.put("msg", "parsed by a consumer of the application");
            completed5(a, json);
            completed5(b, new CodeDto(404));
        });

        List<TraceRecord> spans = f.clientSpans();
        assertEquals(2, spans.size());
        for (TraceRecord span : spans) {
            Map<String, Object> attrs = f.attrs(span);
            assertNull(attrs.toString(), attrs.get("http.response.status_code"));
            assertNull(attrs.toString(), attrs.get("error.type"));
        }
        assertEquals("no status label", 2L, f.zabbix("http.client.calls[GET,svc]"));
    }

    // httpcomponents 5.x Minimal clients (MinimalHttpAsyncClient, MinimalH2AsyncClient): no exec chain

    private static final String MINIMAL5 = "org.apache.hc.client5.http.impl.async.MinimalHttpAsyncClient";

    /** {@code execute(handler, pushHandlerFactory, context)} of a Minimal client: the caller's thread, before any I/O. */
    private void minimal5(Object handler) {
        f.call("APACHE_HTTPCLIENT_5_MINIMAL_BEGIN", MINIMAL5, "execute", new Object[]{null, handler, null, null}, null);
    }

    @Test
    public void hc5AMinimalClientRequestIsOneAsyncSpanKeyedByTheFutureOfDoExecute() throws Exception {
        start();
        final Future future = new Future();
        final Hc5Request req = req5("/delay?q=secret");
        final Hc5ExchangeHandler handler = new Hc5ExchangeHandler(new Hc5Producer(req), new MinimalCallback(future));
        f.server(() -> minimal5(handler));
        assertTrue("open until the future ends", f.clientSpans().isEmpty());
        onThread(() -> completed5(future, new Hc5Response(503, "HTTP/2.0")));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/delay", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("503", attrs.get("http.response.status_code"));
        assertEquals("503", attrs.get("error.type"));
        assertEquals("2", attrs.get("network.protocol.version"));
        assertEquals(serverSpan().getMarker().getDstate().getSpanId(), span.getMarker().getDstate().getParentId());
        assertEquals("injected into the request the producer sends", span.getMarker().getDstate().getSpanIdHex(),
            req.value("traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.errors[GET,svc]"));
    }

    @Test
    public void hc5AMinimalClientExecuteWithAHandlerOfTheApplicationOpensNothing() throws Exception {
        start();
        final Future future = new Future();
        f.server(() -> minimal5(new Hc5ExchangeHandler(new Hc5Producer(req5("/a")), new Object())));
        f.server(() -> minimal5(new Object()));
        onThread(() -> completed5(future, new Hc5Response(200, "HTTP/1.1")));

        assertTrue(f.clientSpans().isEmpty());
    }

    @Test
    public void hc5UnderAnOuterRequestTheKeyIsClaimedAndTheOuterSpanGetsStatusAndAttempts() {
        start();
        final Future future = new Future();
        final Hc5Scope scope = scope5(req5("/redirect"), future);
        f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.HttpComponentsClientHttpRequest",
            "execute", new Object[]{new FakeClientRequest("http://svc:8080/redirect", new FakeHttpHeaders(), "GET")},
            () -> {
                begin5(scope, null);
                attempt5(scope, req5("/redirect"));
                attempt5(scope, req5("/delay"));
                completed5(future, new Hc5Response(200, "HTTP/1.1"));
                return new SimpleClientHttpResponse();
            }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void hc5AnAttemptOfAnUnknownRequestChangesNothing() {
        start();
        f.server(() -> attempt5(scope5(req5("/a"), new Future()), req5("/a")));

        assertTrue(f.clientSpans().isEmpty());
    }

    @Test
    public void hc5EndsFromTwoThreadsAtOnceGiveOneSpanAndOneMetric() throws Exception {
        start();
        for (int i = 0; i < 50; i++) {
            final Future future = new Future();
            final Hc5Scope scope = scope5(req5("/a"), future);
            f.server(() -> begin5(scope, null));
            final java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
            Runnable end = () -> {
                try {
                    barrier.await(5, java.util.concurrent.TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                completed5(future, new Hc5Response(200, "HTTP/1.1"));
            };
            Thread t1 = new Thread(end), t2 = new Thread(end);
            t1.start();
            t2.start();
            t1.join();
            t2.join();
        }

        assertEquals(50, f.clientSpans().size());
        assertEquals(50L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    // HttpAsyncClient 4.x

    private static final String EXEC4 = "org.apache.http.impl.nio.client.MainClientExec";
    private static final String FUTURE4 = "org.apache.http.concurrent.BasicFuture";

    private void begin4(Hc4Handler handler, Hc4Request orig, NestedCalls.Body inside) {
        f.call("APACHE_HTTPASYNCCLIENT_4_BEGIN", EXEC4, "prepare",
            new Object[]{null, new Hc4Host("http", "svc", 8080), orig, null, handler}, inside);
    }

    /** One hop: {@code generateRequest}, then the response of that hop. */
    private void hop4(Hc4Handler handler, int status) {
        f.call("APACHE_HTTPASYNCCLIENT_4_ATTEMPT", EXEC4, "generateRequest", new Object[]{null, null, handler}, null);
        f.call("APACHE_HTTPASYNCCLIENT_4_RESPONSE", EXEC4, "responseReceived",
            new Object[]{null, new Hc4Response(status), null, handler}, null);
    }

    private boolean completed4(Object future, boolean settles) {
        return Boolean.TRUE.equals(f.call("APACHE_HTTPCORE_4_FUTURE_COMPLETED", FUTURE4, "completed",
            new Object[]{future, "result"}, () -> settles));
    }

    private boolean failed4(Object future, Exception ex) {
        return Boolean.TRUE.equals(f.call("APACHE_HTTPCORE_4_FUTURE_FAILED", FUTURE4, "failed",
            new Object[]{future, ex}, () -> true));
    }

    private boolean cancel4(Object future) {
        return Boolean.TRUE.equals(f.call("APACHE_HTTPCORE_4_FUTURE_CANCEL", FUTURE4, "cancel",
            new Object[]{future, true}, () -> true));
    }

    @Test
    public void hc4BeginHopsAndCompletionOnThreeThreadsAreOneAsyncChildSpan() throws Exception {
        start();
        final Future future = new Future();
        final Hc4Handler handler = new Hc4Handler(future);
        final Hc4Request orig = new Hc4Request("POST", "/orders?q=secret");
        f.server(() -> begin4(handler, orig, null));
        assertTrue(f.clientSpans().isEmpty());
        onThread(() -> hop4(handler, 200));
        onThread(() -> completed4(future, true));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/orders", attrs.get("url.full"));
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(serverSpan().getMarker().getDstate().getSpanId(), span.getMarker().getDstate().getParentId());
        assertEquals("injected at the begin", span.getMarker().getDstate().getSpanIdHex(),
            orig.value("traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[POST,svc,200]"));
    }

    @Test
    public void hc4ARedirectIsOneResendAndTheFinalStatusWins() throws Exception {
        start();
        final Future future = new Future();
        final Hc4Handler handler = new Hc4Handler(future);
        f.server(() -> begin4(handler, new Hc4Request("GET", "/redirect"), null));
        onThread(() -> {
            hop4(handler, 302);
            hop4(handler, 200);
            completed4(future, true);
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    @Test
    public void hc4CompletionBeforeTheBeginReturnsStillEndsTheSpan() {
        start();
        final Future future = new Future();
        final Hc4Handler handler = new Hc4Handler(future);
        f.server(() -> begin4(handler, new Hc4Request("GET", "/a"), () -> {
            hop4(handler, 200);
            completed4(future, true);
            return null;
        }));

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
    }

    @Test
    public void hc4AFutureOfAnotherKindCompletedInsideTheBeginOpensNothing() {
        start();
        final Future future = new Future();
        final Hc4Handler handler = new Hc4Handler(future);
        f.server(() -> {
            begin4(handler, new Hc4Request("GET", "/a"), () -> {
                completed4(new Future(), true);
                failed4(new Future(), new IOException("no"));
                cancel4(new Future());
                return null;
            });
            hop4(handler, 200);
            completed4(future, true);
        });

        assertEquals("200", f.attrs(onlyClientSpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void hc4APresetTraceparentIsKeptAndLinked() {
        start();
        final Future future = new Future();
        final Hc4Request orig = new Hc4Request("GET", "/a");
        orig.header("traceparent", APP);
        f.server(() -> {
            begin4(new Hc4Handler(future), orig, null);
            completed4(future, true);
        });

        assertEquals(LINK, f.attrs(onlyClientSpan()).get("zorka.links"));
        assertEquals(1, orig.headers.size());
    }

    @Test
    public void hc4AFailureAndACancelAreTheErrorType() throws Exception {
        start();
        final Future a = new Future(), b = new Future();
        f.server(() -> {
            begin4(new Hc4Handler(a), new Hc4Request("GET", "/a"), null);
            begin4(new Hc4Handler(b), new Hc4Request("GET", "/b"), null);
        });
        onThread(() -> {
            failed4(a, new IOException("refused"));
            cancel4(b);
        });

        List<TraceRecord> spans = f.clientSpans();
        assertEquals(2, spans.size());
        String e1 = (String) f.attrs(spans.get(0)).get("error.type"), e2 = (String) f.attrs(spans.get(1)).get("error.type");
        assertEquals(java.util.Arrays.asList("java.io.IOException", "java.util.concurrent.CancellationException"),
            e1.startsWith("java.io") ? java.util.Arrays.asList(e1, e2) : java.util.Arrays.asList(e2, e1));
    }

    @Test
    public void hc4ACompletionThatDidNotSettleTheFutureChangesNothing() {
        start();
        final Future future = new Future();
        f.server(() -> {
            begin4(new Hc4Handler(future), new Hc4Request("GET", "/a"), null);
            assertFalse(completed4(future, false));
        });
        assertTrue(f.clientSpans().isEmpty());
        completed4(future, true);

        assertEquals(1, f.clientSpans().size());
    }

    @Test
    public void hc4UnderAnOuterRequestTheKeyIsClaimed() {
        start();
        final Future future = new Future();
        final Hc4Handler handler = new Hc4Handler(future);
        f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.HttpComponentsAsyncClientHttpRequest",
            "execute", new Object[]{new FakeClientRequest("http://svc:8080/redirect", new FakeHttpHeaders(), "GET")},
            () -> {
                begin4(handler, new Hc4Request("GET", "/redirect"), null);
                hop4(handler, 302);
                hop4(handler, 200);
                completed4(future, true);
                return new SimpleClientHttpResponse();
            }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
    }

    @Test
    public void hc4AProxyConnectHopIsNoAttempt() throws Exception {
        start();
        final Future future = new Future();
        final Hc4Handler handler = new Hc4Handler(future);
        f.server(() -> begin4(handler, new Hc4Request("GET", "/a"), null));
        onThread(() -> {
            // the tunnel: CONNECT answered 407, then 200, each built in a generateRequest call of its own
            for (int status : new int[]{407, 200}) {
                f.call("APACHE_HTTPASYNCCLIENT_4_ATTEMPT", EXEC4, "generateRequest", new Object[]{null, null, handler},
                    () -> new Hc4Request("CONNECT", "svc:8080"));
                f.call("APACHE_HTTPASYNCCLIENT_4_RESPONSE", EXEC4, "responseReceived",
                    new Object[]{null, new Hc4Response(status), null, handler}, null);
            }
            hop4(handler, 200);
            completed4(future, true);
        });

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertNull(attrs.toString(), attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    // HttpAsyncClient 4.x MinimalHttpAsyncClient: no InternalClientExec

    private static final String MINIMAL4 = "org.apache.http.impl.nio.client.MinimalClientExchangeHandlerImpl";

    @Test
    public void hc4AMinimalClientRequestIsOneAsyncSpanWithTheStatusOfItsResponse() throws Exception {
        start();
        final Future future = new Future();
        final Hc4Request req = new Hc4Request("PUT", "/orders?q=secret");
        final Hc4MinimalHandler handler = new Hc4MinimalHandler(future,
            new Hc4Producer(new Hc4Host("http", "svc", 8080), req));
        f.server(() -> f.call("APACHE_HTTPASYNCCLIENT_4_MINIMAL_BEGIN", MINIMAL4, "start", new Object[]{handler}, null));
        assertTrue(f.clientSpans().isEmpty());
        onThread(() -> {
            f.call("APACHE_HTTPASYNCCLIENT_4_MINIMAL_RESPONSE", MINIMAL4, "responseReceived",
                new Object[]{handler, new Hc4Response(404)}, null);
            completed4(future, true);
        });

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/orders", attrs.get("url.full"));
        assertEquals("PUT", attrs.get("http.request.method"));
        assertEquals("404", attrs.get("http.response.status_code"));
        assertEquals("404", attrs.get("error.type"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(serverSpan().getMarker().getDstate().getSpanId(), span.getMarker().getDstate().getParentId());
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), req.value("traceparent").split("-")[2]);
    }
}
