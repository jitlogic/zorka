package com.jitlogic.zorka.instrument.spring.cloud;

import com.example.feignapp.AccountApi;
import com.example.feignapp.Answer;
import com.example.feignapp.UserApi;
import com.example.http.Wire;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import com.jitlogic.zorka.instrument.test.support.NestedCalls;
import feign.AsyncClient;
import feign.Client;
import feign.MethodMetadata;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import feign.Target;
import okhttp3.Call;
import okhttp3.Interceptor;
import okhttp3.Protocol;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.Assert.*;

/**
 * Probe {@code FEIGN_CLIENT} through the real dispatch, on instrumented clients of a stub {@code feign.Client} over a
 * fixture wire client: one client Span per outermost {@code execute}, its attributes, and the header on the wire.
 */
public class FeignProbesUnitTest {

    private static final String URL = "http://joe:secret@svc:81/users/1?token=x";
    private static final String USER = "com.example.feignapp.UserApi.user";

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start(String... modules) {
        String[] ids = new String[modules.length + 2];
        ids[0] = "http";
        ids[1] = "spring/cloud";
        System.arraycopy(modules, 0, ids, 2, modules.length);
        f = HttpDispatchFixture.start(ids);
    }

    private Wire wire(int... statuses) {
        return (Wire) f.instantiate("com.example.http.WireClient", (Object) statuses);
    }

    private Client client(Wire wire, int calls, String traceparent, Answer answer) {
        return (Client) f.instantiate("com.example.feignapp.FixtureClient", wire, calls, traceparent, answer);
    }

    private Client answering(int status) {
        return client(null, 0, null, () -> new Response(status));
    }

    private static Request request(RequestTemplate template) {
        return new Request(Request.HttpMethod.GET, URL, template);
    }

    /** The request of {@code UserApi.user}, made through a client of the interface {@code type} (null: no target). */
    private static <T> Request userRequest(Class<T> type) {
        try {
            Target<T> target = type != null ? () -> type : null;
            return request(new RequestTemplate(
                new MethodMetadata(UserApi.class.getMethod("user", String.class)), target));
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    private TraceRecord onlySpan() {
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        assertEquals("http", f.type(spans.get(0)));
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
        return spans.get(0);
    }

    private Map<String, Object> onlyAttrs() {
        return f.attrs(onlySpan());
    }

    @Test
    public void aCallIsOneClientSpanNamedAfterTheInterfaceMethod() throws IOException {
        start();
        Response response = new Response(200);

        assertSame(response, client(null, 0, null, () -> response).execute(userRequest(UserApi.class), null));

        Map<String, Object> attrs = onlyAttrs();
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("http://svc:81/users/1", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals("200", String.valueOf(attrs.get("http.response.status_code")));
        assertEquals(USER, attrs.get("code.function.name"));
        assertNull(attrs.get("error.type"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void anErrorStatusIsTheErrorType() throws IOException {
        start();

        answering(404).execute(userRequest(UserApi.class), null);

        assertEquals("404", onlyAttrs().get("error.type"));
    }

    @Test
    public void anInheritedMethodIsNamedAfterTheInterfaceOfTheClient() throws IOException {
        start();

        answering(200).execute(userRequest(AccountApi.class), null);

        assertEquals("com.example.feignapp.AccountApi.user", onlyAttrs().get("code.function.name"));
    }

    @Test
    public void withoutATargetTheDeclaringInterfaceNamesTheCall() throws IOException {
        start();

        answering(200).execute(userRequest(null), null);

        assertEquals(USER, onlyAttrs().get("code.function.name"));
    }

    @Test
    public void aRequestWithoutTemplateOrMetadataHasNoFunctionName() throws IOException {
        start();
        for (RequestTemplate t : new RequestTemplate[]{
            null, new RequestTemplate(null, null), new RequestTemplate(new MethodMetadata(null), null)}) {
            f.clear();

            answering(200).execute(request(t), null);

            Map<String, Object> attrs = onlyAttrs();
            assertFalse(attrs.toString(), attrs.containsKey("code.function.name"));
            assertEquals("http://svc:81/users/1", attrs.get("url.full"));
        }
    }

    @Test
    public void aClientAroundAnotherIsOneSpan() throws IOException {
        start();
        Client outer = (Client) f.instantiate("com.example.feignapp.DelegatingClient", answering(200));

        outer.execute(userRequest(UserApi.class), null);

        assertEquals(USER, onlyAttrs().get("code.function.name"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void anExceptionIsTheErrorTypeAndReachesTheCaller() {
        start();
        IOException boom = new IOException("connection refused");
        Client client = client(null, 0, null, () -> {
            throw boom;
        });

        try {
            client.execute(userRequest(UserApi.class), null);
            fail("no exception");
        } catch (IOException e) {
            assertSame(boom, e);
        }

        Map<String, Object> attrs = onlyAttrs();
        assertEquals("java.io.IOException", attrs.get("error.type"));
        assertEquals(USER, attrs.get("code.function.name"));
    }

    @Test
    public void everyWireAttemptCarriesTheContextOfTheFeignSpan() throws Exception {
        start();
        Wire wire = wire(503, 200);

        client(wire, 2, null, () -> new Response(200)).execute(userRequest(UserApi.class), null);

        TraceRecord span = onlySpan();
        assertEquals(1, f.attrs(span).get("http.request.resend_count"));
        assertEquals(USER, f.attrs(span).get("code.function.name"));
        List<Map<String, String>> sent = sent(wire);
        assertEquals(2, sent.size());
        for (Map<String, String> headers : sent) {
            assertEquals(span.getMarker().getDstate().getSpanIdHex(), headers.get("traceparent").split("-")[2]);
        }
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aTraceparentOfTheApplicationIsKept() throws Exception {
        start();
        String own = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
        Wire wire = wire(200);

        client(wire, 1, own, () -> new Response(200)).execute(userRequest(UserApi.class), null);

        onlySpan();
        assertEquals(own, sent(wire).get(0).get("traceparent"));
    }

    /** {@code Http2Client} has both methods: the async one returns before the response, so only the other is a call. */
    @Test
    public void theAsyncMethodOfAClientIsNotTraced() throws IOException {
        start();
        Object both = f.instantiate("com.example.feignapp.BothClient");
        @SuppressWarnings("unchecked")
        AsyncClient<Object> async = (AsyncClient<Object>) both;

        async.execute(userRequest(UserApi.class), null, Optional.empty());
        assertEquals(0, f.spans().size());

        ((Client) both).execute(userRequest(UserApi.class), null);
        onlySpan();
    }

    /**
     * {@code feign.okhttp.OkHttpClient}: the OkHttp call opens no Span of its own and adds its attempts
     * to the Feign Span.
     */
    @Test
    public void anOkHttpCallUnderAFeignClientIsInner() throws IOException {
        start("http/okhttp");
        okhttp3.Request req = new okhttp3.Request("GET", "http://svc:81/users/1");
        Interceptor bridge = (Interceptor) f.instantiate("okhttp3.internal.http.BridgeInterceptor");
        Call call = (Call) f.instantiate("okhttp3.internal.connection.RealCall", req,
            new okhttp3.Response(req, 200, Protocol.HTTP_1_1), null, bridge);
        Client client = client(null, 0, null, () -> new Response(call.execute().code()));

        client.execute(userRequest(UserApi.class), null);

        Map<String, Object> attrs = onlyAttrs();
        assertEquals(USER, attrs.get("code.function.name"));
        assertEquals("200", String.valueOf(attrs.get("http.response.status_code")));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    /** The request of {@code feign.http2client.Http2Client}, as the JDK client's Probe reads it. */
    public static final class JdkRequest {
        public String method() {
            return "GET";
        }

        public URI uri() {
            return URI.create("http://svc:81/users/1");
        }
    }

    @Test
    public void aJdkClientSendUnderAFeignClientIsInner() throws IOException {
        start("http/jdk-client");
        NestedCalls calls = new NestedCalls(f.fixture());
        Client client = client(null, 0, null, () -> {
            try {
                calls.call("JDK_HTTP_CLIENT_SEND", "jdk.internal.net.http.HttpClientFacade", "send",
                    new Object[]{null, new JdkRequest(), null}, null);
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
            return new Response(200);
        });

        client.execute(userRequest(UserApi.class), null);

        assertEquals(USER, onlyAttrs().get("code.function.name"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    /** A Feign call inside an OkHttp interceptor is no request of its own and does not name the one around it. */
    @Test
    public void aCallInsideAWireClientLeavesItsSpanAlone() throws IOException {
        start("http/okhttp");
        Client client = answering(200);
        Interceptor asking = chain -> {
            client.execute(userRequest(UserApi.class), null);
            return chain.proceed(chain.request());
        };
        okhttp3.Request req = new okhttp3.Request("GET", "http://other:8080/a");
        Call call = (Call) f.instantiate("okhttp3.internal.connection.RealCall", req,
            new okhttp3.Response(req, 200, Protocol.HTTP_1_1), null, asking);

        call.execute();

        Map<String, Object> attrs = onlyAttrs();
        assertEquals("other", attrs.get("server.address"));
        assertFalse(attrs.toString(), attrs.containsKey("code.function.name"));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, String>> sent(Wire wire) throws ReflectiveOperationException {
        return (List<Map<String, String>>) wire.getClass().getMethod("sent").invoke(wire);
    }
}
