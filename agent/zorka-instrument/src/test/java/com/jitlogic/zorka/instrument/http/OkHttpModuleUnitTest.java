package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.libs.fake.FakeClientRequest;
import com.jitlogic.zorka.instrument.libs.fake.FakeHttpHeaders;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Interceptor;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.io.IOException;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The Probes of {@code http/okhttp} through the real submitter and guard ({@link NestedCalls}) on the stand-ins of
 * the test package {@code okhttp3}: {@code Call.execute} / {@code enqueue}, the per-attempt
 * {@code BridgeInterceptor.intercept} with its {@code Request.newBuilder()}, and the {@code Callback} ends.
 */
public class OkHttpModuleUnitTest {

    private static final String APP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final String LINK = "0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331";
    private static final String REAL_CALL = "okhttp3.internal.connection.RealCall";
    private static final String BRIDGE = "okhttp3.internal.http.BridgeInterceptor";

    /** {@code RealCall}: only its request (the bodies of the calls are the test's). */
    public static final class FakeCall implements Call {
        final Request request;

        FakeCall(Request request) {
            this.request = request;
        }

        @Override
        public Request request() {
            return request;
        }

        @Override
        public Response execute() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void enqueue(Callback callback) {
            throw new UnsupportedOperationException();
        }
    }

    /** {@code RealInterceptorChain}: the call and the application's request. */
    public static final class FakeChain implements Interceptor.Chain {
        final Call call;
        final Request request;

        FakeChain(Call call, Request request) {
            this.call = call;
            this.request = request;
        }

        @Override
        public Request request() {
            return request;
        }

        @Override
        public Call call() {
            return call;
        }

        @Override
        public Response proceed(Request request) {
            throw new UnsupportedOperationException();
        }
    }

    /** An application callback. */
    public static final class AppCallback implements Callback {
        @Override
        public void onFailure(Call call, IOException e) {
        }

        @Override
        public void onResponse(Call call, Response response) {
        }
    }

    private KeyedClientFixture f;
    /** The network requests the attempts built. */
    private final List<Request> sent = new ArrayList<Request>();

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... props) {
        f = new KeyedClientFixture(true, new String[]{"http", "http/okhttp", "http/spring-client"}, props);
    }

    private Object execute(Call call, NestedCalls.Body body) {
        return f.call("OKHTTP_EXECUTE", REAL_CALL, "execute", new Object[]{call}, body);
    }

    private void enqueue(Call call, Callback cb) {
        f.call("OKHTTP_ENQUEUE", REAL_CALL, "enqueue", new Object[]{call, cb}, null);
    }

    /** {@code Request.newBuilder()} as instrumented, returning a new builder of {@code req}. */
    private Request.Builder newBuilder(Request req) {
        return (Request.Builder) f.call("OKHTTP_INJECT", "okhttp3.Request", "newBuilder", new Object[]{req},
            req::newBuilder);
    }

    /** One attempt: {@code BridgeInterceptor.intercept} builds the network request and gets the response. */
    private Response attempt(Call call, int status) {
        return (Response) f.call("OKHTTP_ATTEMPT", BRIDGE, "intercept",
            new Object[]{null, new FakeChain(call, call.request())}, () -> {
                Request.Builder b = newBuilder(call.request());
                b.header("Host", "svc");
                Request net = b.build();
                sent.add(net);
                return new Response(net, status, Protocol.HTTP_1_1);
            });
    }

    private void onResponse(Callback cb, Call call, Response resp) {
        f.call("OKHTTP_RESPONSE", AppCallback.class.getName(), "onResponse", new Object[]{cb, call, resp}, null);
    }

    private void onFailure(Callback cb, Call call, IOException e) {
        f.call("OKHTTP_FAILURE", AppCallback.class.getName(), "onFailure", new Object[]{cb, call, e}, null);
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

    private String spanId(TraceRecord span) {
        return span.getMarker().getDstate().getSpanIdHex();
    }

    @Test
    public void executeIsOneClientSpan() {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc:8080/delay?q=1"));
        f.server(() -> execute(call, () -> attempt(call, 200)));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/delay", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(8080, attrs.get("server.port"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("1.1", attrs.get("network.protocol.version"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(spanId(span), sent.get(0).header("traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void twoAttemptsOfAnExecuteAreOneResendAndBothGetTheContext() {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/redirect"));
        f.server(() -> execute(call, () -> {
            attempt(call, 302);
            return attempt(call, 200);
        }));

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(2, sent.size());
        assertEquals(sent.get(0).header("traceparent"), sent.get(1).header("traceparent"));
        assertEquals(spanId(span), sent.get(1).header("traceparent").split("-")[2]);
    }

    @Test
    public void theAppsRequestIsNeitherReplacedNorWritten() {
        start();
        final Request user = new Request("GET", "http://svc/a");
        final Call call = new FakeCall(user);
        f.server(() -> execute(call, () -> attempt(call, 200)));

        assertSame(user, call.request());
        assertNull(user.header("traceparent"));
        assertEquals(0, user.headers().size());
        assertNotNull("the network request got it", sent.get(0).header("traceparent"));
    }

    @Test
    public void anAppTraceparentOnAnExecuteIsKeptAndLinkedOnce() {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/a", "traceparent", APP));
        f.server(() -> execute(call, () -> {
            attempt(call, 302);
            return attempt(call, 200);
        }));

        TraceRecord span = onlyClientSpan();
        assertEquals(LINK, f.attrs(span).get("zorka.links"));
        assertEquals(APP, sent.get(0).header("traceparent"));
        assertEquals(APP, sent.get(1).header("traceparent"));
        assertEquals("still a child of the caller's Span", serverSpan().getMarker().getDstate().getSpanId(),
            span.getMarker().getDstate().getParentId());
    }

    @Test
    public void anAppTracestateOnAnExecuteIsKept() {
        start();
        for (String app : new String[]{null, "app=1"}) {
            sent.clear();
            final Call call = new FakeCall(app == null ? new Request("GET", "http://svc/a")
                : new Request("GET", "http://svc/a", "tracestate", app));
            f.server(KeyedClientFixture.UPSTREAM, () -> execute(call, () -> attempt(call, 200)));

            assertEquals(app != null ? app : "up=1", sent.get(0).header("tracestate"));
            assertNotNull(sent.get(0).header("traceparent"));
        }
    }

    @Test
    public void a404IsTheErrorType() {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/status"));
        f.server(() -> execute(call, () -> attempt(call, 404)));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("404", attrs.get("http.response.status_code"));
        assertEquals("404", attrs.get("error.type"));
    }

    @Test
    public void anIOExceptionIsTheErrorTypeAndRethrown() {
        start();
        final Call call = new FakeCall(new Request("POST", "http://svc/a"));
        final ConnectException refused = new ConnectException("refused");
        final Throwable[] thrown = new Throwable[1];
        f.server(() -> {
            try {
                execute(call, () -> {
                    throw refused;
                });
            } catch (IllegalStateException e) {
                thrown[0] = e.getCause();
            }
        });

        assertSame(refused, thrown[0]);
        assertEquals("java.net.ConnectException", f.attrs(onlyClientSpan()).get("error.type"));
        assertEquals(1L, f.zabbix("http.client.errors[POST,svc]"));
    }

    @Test
    public void enqueueIsOneAsyncSpanEndedByTheCallback() throws Exception {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc:8080/delay"));
        final Callback cb = new AppCallback();
        f.server(() -> enqueue(call, cb));
        assertTrue(f.clientSpans().isEmpty());

        onThread(() -> {
            Response r = attempt(call, 200);
            onResponse(cb, call, r);
        });

        TraceRecord span = onlyClientSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("http://svc:8080/delay", attrs.get("url.full"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("1.1", attrs.get("network.protocol.version"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals("child of the caller's Span", serverSpan().getMarker().getDstate().getSpanId(),
            span.getMarker().getDstate().getParentId());
        assertEquals(spanId(span), sent.get(0).header("traceparent").split("-")[2]);
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void twoAttemptsOfAnEnqueueAreOneResend() throws Exception {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/redirect"));
        final Callback cb = new AppCallback();
        f.server(() -> enqueue(call, cb));
        onThread(() -> {
            attempt(call, 302);
            onResponse(cb, call, attempt(call, 200));
        });

        TraceRecord span = onlyClientSpan();
        assertEquals(1, f.attrs(span).get("http.request.resend_count"));
        assertEquals(spanId(span), sent.get(1).header("traceparent").split("-")[2]);
    }

    @Test
    public void anAppTraceparentOnAnEnqueueIsKeptAndLinkedOnce() throws Exception {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/a", "traceparent", APP));
        final Callback cb = new AppCallback();
        f.server(() -> enqueue(call, cb));
        onThread(() -> {
            attempt(call, 302);
            onResponse(cb, call, attempt(call, 200));
        });

        TraceRecord span = onlyClientSpan();
        assertEquals(LINK, f.attrs(span).get("zorka.links"));
        assertEquals(APP, sent.get(0).header("traceparent"));
        assertEquals(APP, sent.get(1).header("traceparent"));
    }

    @Test
    public void anAppTracestateOnAnEnqueueIsKept() throws Exception {
        start();
        for (String app : new String[]{null, "app=1"}) {
            sent.clear();
            final Call call = new FakeCall(app == null ? new Request("GET", "http://svc/a")
                : new Request("GET", "http://svc/a", "tracestate", app));
            final Callback cb = new AppCallback();
            f.server(KeyedClientFixture.UPSTREAM, () -> enqueue(call, cb));
            onThread(() -> onResponse(cb, call, attempt(call, 200)));

            assertEquals(app != null ? app : "up=1", sent.get(0).header("tracestate"));
            assertNotNull(sent.get(0).header("traceparent"));
        }
    }

    @Test
    public void onFailureEndsWithTheErrorType() throws Exception {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/a"));
        final Callback cb = new AppCallback();
        f.server(() -> enqueue(call, cb));
        onThread(() -> onFailure(cb, call, new ConnectException("refused")));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("java.net.ConnectException", attrs.get("error.type"));
        assertEquals(1L, f.zabbix("http.client.errors[GET,svc]"));
    }

    @Test
    public void aCallbackOfAnUnknownCallDoesNothing() {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/a"));
        onResponse(new AppCallback(), call, new Response(call.request(), 200, Protocol.HTTP_1_1));
        onFailure(new AppCallback(), call, new IOException("x"));

        assertTrue(f.clientSpans().isEmpty());
        assertEquals(0L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void executeUnderSpringIsInnerAndReportsToTheSpringSpan() {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/redirect"));
        f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.OkHttp3ClientHttpRequest",
            "execute", new Object[]{new FakeClientRequest("http://svc/redirect", new FakeHttpHeaders(), "GET")},
            () -> {
                execute(call, () -> {
                    attempt(call, 302);
                    return attempt(call, 200);
                });
                return new SimpleClientHttpResponse();
            }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void enqueueUnderSpringIsInnerAndReportsToTheSpringSpan() {
        start();
        final Call call = new FakeCall(new Request("GET", "http://svc/a"));
        final Callback cb = new AppCallback();
        f.server(() -> f.call("SPRING_WEB_HTTP_CLIENT", "org.springframework.http.client.OkHttp3ClientHttpRequest",
            "execute", new Object[]{new FakeClientRequest("http://svc/a", new FakeHttpHeaders(), "GET")},
            () -> {
                enqueue(call, cb);
                attempt(call, 503);
                onResponse(cb, call, sentResponse(503));
                return new SimpleClientHttpResponse();
            }));

        Map<String, Object> attrs = f.attrs(onlyClientSpan());
        assertEquals("503", attrs.get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    private Response sentResponse(int status) {
        return new Response(sent.get(sent.size() - 1), status, Protocol.HTTP_1_1);
    }

    @Test
    public void aNewBuilderOutsideAnAttemptOrASecondOneInsideGetsNothing() {
        start();
        final Request user = new Request("GET", "http://svc/a");
        final Call call = new FakeCall(user);
        final Request.Builder[] second = new Request.Builder[1];
        f.server(() -> execute(call, () -> {
            Request.Builder outside = newBuilder(user);
            assertNull(outside.build().header("traceparent"));
            return f.call("OKHTTP_ATTEMPT", BRIDGE, "intercept", new Object[]{null, new FakeChain(call, user)},
                () -> {
                    Request net = newBuilder(user).build();
                    sent.add(net);
                    second[0] = newBuilder(user);
                    return new Response(net, 200, Protocol.HTTP_1_1);
                });
        }));

        assertNotNull(sent.get(0).header("traceparent"));
        assertNull("an application network interceptor's builder", second[0].build().header("traceparent"));
    }

    @Test
    public void protocolVersions() {
        assertEquals("1.0", OkHttpModule.protocolVersion(Protocol.HTTP_1_0));
        assertEquals("1.1", OkHttpModule.protocolVersion(Protocol.HTTP_1_1));
        assertEquals("2", OkHttpModule.protocolVersion(Protocol.HTTP_2));
        assertEquals("2", OkHttpModule.protocolVersion(Protocol.H2_PRIOR_KNOWLEDGE));
        assertNull(OkHttpModule.protocolVersion(Protocol.QUIC));
        assertNull(OkHttpModule.protocolVersion(null));
    }
}
