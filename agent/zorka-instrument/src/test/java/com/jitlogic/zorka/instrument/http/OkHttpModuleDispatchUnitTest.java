package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Interceptor;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The matchers of {@code http/okhttp} through the real dispatch ({@link HttpDispatchFixture}) on classes named and
 * shaped as OkHttp's: {@code Call.execute} and {@code enqueue} of an implementing class, the application's
 * {@code Callback}.
 */
public class OkHttpModuleDispatchUnitTest {

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private TraceRecord onlySpan() {
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    /** No keyed request (an Async Span) of these keys is still open: each one is unknown or ended. */
    private void assertNoOpenRequest(Object... keys) {
        RequestRegistry<ClientSlot> clients = f.fixture().module(HttpModule.class).clients();
        for (Object key : keys) {
            ClientSlot s = clients.get(key);
            assertTrue("open keyed request of " + key, s == null || s.isEnded());
        }
    }

    @Test
    public void executeOfACallIsOneClientSpan() throws Exception {
        f = HttpDispatchFixture.start(new String[]{"http", "http/okhttp"});
        Request req = new Request("GET", "http://svc:8080/a");
        Call call = (Call) f.instantiate("okhttp3.internal.connection.RealCall", req,
            new Response(req, 201, Protocol.HTTP_2), null);

        assertEquals(201, call.execute().code());

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("http://svc:8080/a", attrs.get("url.full"));
        assertEquals("201", attrs.get("http.response.status_code"));
        assertEquals("2", attrs.get("network.protocol.version"));
    }

    @Test
    public void enqueueEndsAtTheApplicationsCallback() {
        f = HttpDispatchFixture.start(new String[]{"http", "http/okhttp"});
        List<Object> calls = new ArrayList<Object>();
        Callback cb = (Callback) f.instantiate("com.example.okhttp.RecordingCallback", calls);
        Request req = new Request("POST", "http://svc:8080/a");
        Call call = (Call) f.instantiate("okhttp3.internal.connection.RealCall", req,
            new Response(req, 503, Protocol.HTTP_1_1), null);

        call.enqueue(cb);

        assertEquals(1, calls.size());
        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("503", attrs.get("http.response.status_code"));
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals(1L, f.zabbix("http.client.errors[POST,svc,503]"));
    }

    /**
     * A {@code Call} decorating OkHttp's: the one Span is OkHttp's call's, so the attempts (keyed by
     * {@code chain.call()}, always OkHttp's own) belong to it: a retried attempt is one resend.
     */
    @Test
    public void executeOfADecoratingCallIsOneSpanCountingTheAttempts() throws Exception {
        f = HttpDispatchFixture.start(new String[]{"http", "http/okhttp"});
        Request req = new Request("GET", "http://svc:8080/a");
        Interceptor bridge = (Interceptor) f.instantiate("okhttp3.internal.http.BridgeInterceptor");
        Call real = (Call) f.instantiate("okhttp3.internal.connection.RealCall", req,
            new Response(req, 201, Protocol.HTTP_1_1), null, bridge);
        Call call = (Call) f.instantiate("com.example.okhttp.DecoratingCall", real);

        assertEquals(201, call.execute().code());

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("201", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void enqueueOfADecoratingCallIsOneSpanEndedAtTheCallback() {
        f = HttpDispatchFixture.start(new String[]{"http", "http/okhttp"});
        List<Object> calls = new ArrayList<Object>();
        Callback cb = (Callback) f.instantiate("com.example.okhttp.RecordingCallback", calls);
        Request req = new Request("GET", "http://svc:8080/a");
        Call real = (Call) f.instantiate("okhttp3.internal.connection.RealCall", req,
            new Response(req, 200, Protocol.HTTP_1_1), null);
        Call call = (Call) f.instantiate("com.example.okhttp.DecoratingCall", real);

        call.enqueue(cb);

        assertEquals(1, calls.size());
        assertEquals("200", f.attrs(onlySpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertNoOpenRequest(call, real);
    }

    /** OkHttp 4.0 to 4.4: {@code RealCall} is still {@code okhttp3.RealCall}; hooked side by side with the moved one. */
    @Test
    public void executeOfTheEarlyOkHttp4RealCallIsOneSpanCountingTheAttempts() throws Exception {
        f = HttpDispatchFixture.start(new String[]{"http", "http/okhttp"});
        Request req = new Request("GET", "http://svc:8080/a");
        Interceptor bridge = (Interceptor) f.instantiate("okhttp3.internal.http.BridgeInterceptor");
        Call call = (Call) f.instantiate("okhttp3.RealCall", req, new Response(req, 201, Protocol.HTTP_1_1), bridge);

        assertEquals(201, call.execute().code());

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("201", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void enqueueOfTheEarlyOkHttp4RealCallIsOneSpanCountingTheAttempts() {
        f = HttpDispatchFixture.start(new String[]{"http", "http/okhttp"});
        List<Object> calls = new ArrayList<Object>();
        Callback cb = (Callback) f.instantiate("com.example.okhttp.RecordingCallback", calls);
        Request req = new Request("POST", "http://svc:8080/a");
        Interceptor bridge = (Interceptor) f.instantiate("okhttp3.internal.http.BridgeInterceptor");
        Call call = (Call) f.instantiate("okhttp3.RealCall", req, new Response(req, 503, Protocol.HTTP_1_1), bridge);

        call.enqueue(cb);

        assertEquals(1, calls.size());
        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("503", attrs.get("http.response.status_code"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.errors[POST,svc,503]"));
        assertNoOpenRequest(call);
    }
}
