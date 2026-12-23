package com.jitlogic.zorka.instrument.http;

import com.example.http.Keyed;
import com.example.http.Outer;
import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.example.http.Wire;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpResponse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static org.junit.Assert.*;

/**
 * {@code SPRING_WEB_HTTP_CLIENT} on instrumented fixture classes named as Spring's, through the real dispatch: the
 * wrapper and the factory's request are one client Span, and a request an interceptor makes itself is no part of it.
 * Each case runs with every shape of Spring's interceptor chain.
 */
@RunWith(Parameterized.class)
public class SpringClientModuleNestingUnitTest {

    private static final String SERVLET = "com.example.http.TestServlet";
    private static final String WIRE = "com.example.http.WireClient";
    private static final String SIMPLE = "org.springframework.http.client.SimpleClientHttpRequest";
    private static final String INTERCEPTING = "org.springframework.http.client.InterceptingClientHttpRequest";
    private static final String CHAIN_4 = INTERCEPTING + "$RequestExecution";
    private static final String CHAIN_6 = INTERCEPTING + "$InterceptingRequestExecution";
    private static final String CHAIN_7 = INTERCEPTING + "$EndOfChainRequestExecution";

    private static final String OWN = "http://svc:8080/x";
    private static final String TOKEN = "http://auth:9000/token";

    @Parameterized.Parameters(name = "{0}")
    public static List<Object[]> chains() {
        return Arrays.asList(new Object[]{"Framework 4.2", CHAIN_4}, new Object[]{"Framework 6", CHAIN_6},
            new Object[]{"Framework 7", CHAIN_7});
    }

    private final String chain;

    private HttpDispatchFixture f;

    public SpringClientModuleNestingUnitTest(String name, String chain) {
        this.chain = chain;
    }

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start() {
        f = HttpDispatchFixture.start(new String[]{"http", "http/spring-client"});
    }

    private List<TraceRecord> clientSpans() {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord s : f.spans()) {
            if ("CLIENT".equals(f.attrs(s).get("span.kind"))) {
                ret.add(s);
            }
        }
        return ret;
    }

    private Map<String, Object> onlyClientAttrs() {
        List<TraceRecord> spans = clientSpans();
        assertEquals(f.spans().toString(), 1, spans.size());
        return f.attrs(spans.get(0));
    }

    private void inServer(Runnable body) {
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate(SERVLET, body);
        servlet.service(new TestRequest("GET", "/front"), new TestResponse(200));
    }

    /** Runs the call inside a server request. @return what it threw, or null */
    private Throwable call(Callable<Object> body) {
        final Throwable[] thrown = new Throwable[1];
        inServer(() -> {
            try {
                body.call();
            } catch (Throwable e) {
                thrown[0] = e;
            }
            assertFalse("no client request is left open", f.fixture().module(HttpModule.class).clientActive());
        });
        return thrown[0];
    }

    private Wire wire(int... statuses) {
        return (Wire) f.instantiate(WIRE, (Object) statuses);
    }

    /** A request of the factory: its {@code execute()} makes one call of the wire client. */
    private ClientHttpRequest simple(String url, Wire wire) {
        Runnable send = () -> wire.send(new HashMap<String, String>(), url);
        return (ClientHttpRequest) f.instantiate(SIMPLE, new HttpHeaders(), url, "GET", send);
    }

    private ClientHttpRequest intercepted(String url, Wire wire, ClientHttpRequestInterceptor... interceptors) {
        ClientHttpRequestExecution execution;
        if (!CHAIN_7.equals(chain)) {
            execution = (ClientHttpRequestExecution) f.instantiate(chain, Arrays.asList(interceptors).iterator());
        } else {
            execution = (ClientHttpRequestExecution) f.instantiate(chain);
            for (int i = interceptors.length - 1; i >= 0; i--) {
                ClientHttpRequestInterceptor interceptor = interceptors[i];
                ClientHttpRequestExecution next = execution;
                execution = (request, body) -> interceptor.intercept(request, body, next);
            }
        }
        return (ClientHttpRequest) f.instantiate(INTERCEPTING, simple(url, wire), url, "GET", execution);
    }

    /** Makes {@code nested} (a token request, say) and goes on down the chain. */
    private static ClientHttpRequestInterceptor after(ClientHttpRequest nested) {
        return (request, body, execution) -> {
            nested.execute();
            return execution.execute(request, body);
        };
    }

    private void assertOneOwnRequestAnswering200() {
        Map<String, Object> attrs = onlyClientAttrs();
        assertEquals(OWN, attrs.get("url.full"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,200]"));
    }

    @Test
    public void anInterceptingWrapperAroundASimpleRequestIsOneClientSpan() {
        start();
        SimpleClientHttpResponse.ASKED.set(0);
        final HttpHeaders headers = new HttpHeaders();
        final ClientHttpRequest simple = (ClientHttpRequest) f.instantiate(SIMPLE, headers, "http://svc:8080/x?q=1",
            "GET", null);
        final ClientHttpRequest req = (ClientHttpRequest) f.instantiate(INTERCEPTING, simple, "http://svc:8080/x?q=1",
            "GET");
        final Object[] resp = new Object[1];

        assertNull(call(() -> resp[0] = req.execute()));

        assertTrue(resp[0] instanceof SimpleClientHttpResponse);
        List<TraceRecord> spans = clientSpans();
        Map<String, Object> attrs = onlyClientAttrs();
        assertEquals(OWN, attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals(1, headers.values("traceparent").size());
        assertEquals(spans.get(0).getMarker().getDstate().getSpanIdHex(),
            headers.getFirst("traceparent").split("-")[2]);
        assertEquals("the Simple response was never asked", 0, SimpleClientHttpResponse.ASKED.get());
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void aRequestAnInterceptorMakesIsNoResend() {
        start();
        ClientHttpRequest req = intercepted(OWN, wire(200), after(simple(TOKEN, wire(200))));

        assertNull(call(req::execute));

        assertOneOwnRequestAnswering200();
    }

    @Test
    public void theOwnCallFailingDoesNotKeepTheStatusOfTheNestedOne() {
        start();
        ClientHttpRequest req = intercepted(OWN, wire(-1), after(simple(TOKEN, wire(200))));

        assertTrue(call(req::execute) instanceof IllegalStateException);

        Map<String, Object> attrs = onlyClientAttrs();
        assertEquals(OWN, attrs.get("url.full"));
        assertNull(attrs.get("http.response.status_code"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals("java.lang.IllegalStateException", attrs.get("error.type"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
        assertEquals(1L, f.zabbix("http.client.errors[GET,svc]"));
    }

    @Test
    public void proceedingTwiceIsOneResend() {
        start();
        ClientHttpRequest req = intercepted(OWN, wire(503, 200), (request, body, execution) -> {
            execution.execute(request, body);
            return execution.execute(request, body);
        });

        assertNull(call(req::execute));

        Map<String, Object> attrs = onlyClientAttrs();
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    @Test
    public void proceedingAgainToAnotherHostIsAResend() {
        start();
        ClientHttpRequest other = simple("http://other:8080/x", wire(200));
        ClientHttpRequest req = intercepted(OWN, wire(503), (request, body, execution) -> {
            execution.execute(request, body);
            return execution.execute(other, body);
        });

        assertNull(call(req::execute));

        Map<String, Object> attrs = onlyClientAttrs();
        assertEquals(OWN, attrs.get("url.full"));
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    @Test
    public void aNestedRequestWithAnInterceptorChainOfItsOwnIsNoResend() {
        start();
        ClientHttpRequest deeper = simple("http://deeper:7000/key", wire(200));
        ClientHttpRequest token = intercepted(TOKEN, wire(401, 200), after(deeper), (request, body, execution) -> {
            execution.execute(request, body);
            return execution.execute(request, body);
        });
        ClientHttpRequest req = intercepted(OWN, wire(200), after(token));

        assertNull(call(req::execute));

        assertOneOwnRequestAnswering200();
    }

    @Test
    public void aNestedCallOfAKeyedClientIsNoAttemptAndHasNoSpan() {
        start();
        Keyed keyed = (Keyed) f.instantiate("com.example.http.KeyedCalls");
        Object first = new Object();
        Object second = new Object();
        ClientHttpRequest req = intercepted(OWN, wire(200), (request, body, execution) -> {
            keyed.begin(first, TOKEN, new HashMap<String, String>());
            keyed.status(first, 503);
            keyed.end(first, 503, null);
            keyed.begin(second, TOKEN, new HashMap<String, String>()); // ends after the outer request did
            return execution.execute(request, body);
        });

        assertNull(call(() -> {
            req.execute();
            keyed.status(second, 500);
            keyed.end(second, 500, null);
            return null;
        }));

        assertOneOwnRequestAnswering200();
        assertEquals("the server request and the client request", 2, f.spans().size());
    }

    @Test
    public void anOuterRequestWithoutUrlTakesTheApplicationsOwnUrlNotTheNestedOne() {
        start();
        Map<String, String> tokenHeaders = new HashMap<String, String>();
        Wire tokenWire = wire(200);
        Runnable send = () -> tokenWire.send(tokenHeaders, TOKEN);
        ClientHttpRequest token = (ClientHttpRequest) f.instantiate(SIMPLE, new HttpHeaders(), TOKEN, "POST", send);
        ClientHttpRequest req = intercepted(OWN, wire(200), after(token));
        // a begin point that knows no URL (a provider SDK, say) around the intercepted request
        Outer outer = (Outer) f.instantiate("com.example.http.OuterClient", (Wire) (headers, url) -> {
            try {
                req.execute();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return 200;
        });

        assertNull(call(() -> outer.executeBare(null, "unused")));

        Map<String, Object> attrs = onlyClientAttrs();
        assertEquals(OWN, attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertNull(attrs.get("http.request.resend_count"));
        assertEquals("the nested call still propagates the trace",
            clientSpans().get(0).getMarker().getDstate().getSpanIdHex(), tokenHeaders.get("traceparent").split("-")[2]);
    }

    @Test
    public void anInterceptorThrowingLeavesTheNextRequestCountedNormally() {
        for (boolean nestedFirst : new boolean[]{false, true}) {
            start();
            IOException refused = new IOException("refused");
            ClientHttpRequest token = simple(TOKEN, wire(200));
            ClientHttpRequest failing = intercepted(OWN, wire(200), (request, body, execution) -> {
                if (nestedFirst) {
                    token.execute();
                }
                throw refused;
            });

            assertSame(refused, call(failing::execute));
            Map<String, Object> attrs = onlyClientAttrs();
            assertNull(attrs.get("http.response.status_code"));
            assertNull(attrs.get("http.request.resend_count"));
            assertEquals("java.io.IOException", attrs.get("error.type"));

            f.clear();
            assertNull(call(intercepted(OWN, wire(503, 200), (request, body, execution) -> {
                execution.execute(request, body);
                return execution.execute(request, body);
            })::execute));
            attrs = onlyClientAttrs();
            assertEquals(1, attrs.get("http.request.resend_count"));
            assertEquals(2L, f.zabbix("http.client.calls[]"));
            f.close();
            f = null;
        }
    }
}
