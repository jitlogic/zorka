package com.jitlogic.zorka.instrument.libs;

import com.example.http.TestRequest;
import com.example.http.TestResponse;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import org.junit.After;
import org.junit.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpResponse;
import org.springframework.ws.client.core.WebServiceMessageCallback;
import org.springframework.ws.client.core.WebServiceMessageExtractor;
import org.springframework.ws.server.EndpointAdapter;
import org.springframework.ws.server.endpoint.MethodEndpoint;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * Module {@code libs/springws} through the real dispatch, on instrumented fixture classes named as Spring WS's: the
 * endpoint adapter adds the SOAP operation to the servlet's {@code http} server Span and feeds
 * {@code soap.server.request.duration}; {@code WebServiceTemplate} opens the one client Span of a SOAP call.
 */
public class SpringWsModuleUnitTest {

    private static final String TEMPLATE = "org.springframework.ws.client.core.WebServiceTemplate";
    private static final String SIMPLE = "org.springframework.http.client.SimpleClientHttpRequest";
    private static final String[] CLIENT_MODULES = {"http", "http/spring-client", "libs/springws"};
    private static final String URL = "http://svc:8080/ws/echo?x=1";

    private static final String ADAPTER = "org.springframework.ws.server.endpoint.adapter.DefaultMethodEndpointAdapter";

    /** The application's endpoint class. */
    public static class EchoEndpoint {
        public String echo(String text) {
            return text;
        }
    }

    /** The application's request payload (a JAXB class). */
    public static class EchoRequest {
    }

    /** Stands in for {@code SoapFaultClientException}. */
    public static class FaultException extends RuntimeException {
        public FaultException() {
            super("fault");
        }
    }

    /** An endpoint that is no {@code MethodEndpoint} (a {@code PayloadEndpoint} of the application). */
    public static class PlainEndpoint {
    }

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
            f = null;
        }
    }

    private void start(String... modules) {
        f = HttpDispatchFixture.start(modules.length > 0 ? modules : new String[]{"http", "libs/springws"});
    }

    private static Method echoMethod() {
        try {
            return EchoEndpoint.class.getMethod("echo", String.class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A JDK proxy standing in for the endpoint bean: its class is never the endpoint class. */
    private static Object proxyBean() {
        return Proxy.newProxyInstance(SpringWsModuleUnitTest.class.getClassLoader(), new Class<?>[]{Runnable.class},
            (p, m, a) -> null);
    }

    private EndpointAdapter adapter(Exception failure) {
        return (EndpointAdapter) f.instantiate(ADAPTER, (Runnable) () -> { }, failure);
    }

    /** Dispatches a POST {@code /springws/ws/echo} through the servlet begin point, running {@code body} inside. */
    private Map<String, Object> request(Runnable body) {
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate("com.example.http.TestServlet", body);
        f.clear();
        servlet.service(new TestRequest("POST", "/springws/ws/echo"), new TestResponse(200));
        assertEquals(f.spans().toString(), 1, f.spans().size());
        return f.attrs(f.spans().get(0));
    }

    private static Runnable invoke(EndpointAdapter adapter, Object endpoint, Throwable[] thrown) {
        return () -> {
            try {
                adapter.invoke(null, endpoint);
            } catch (Exception e) {
                thrown[0] = e;
            }
        };
    }

    // server

    @Test
    public void methodEndpointSetsTheDeclaringClassAndMethodOnTheServerSpanAndCountsTheCall() {
        start();
        Throwable[] thrown = new Throwable[1];

        Map<String, Object> attrs = request(invoke(adapter(null),
            new MethodEndpoint(proxyBean(), echoMethod(), false), thrown));

        assertNull(thrown[0]);
        assertEquals(EchoEndpoint.class.getName(), attrs.get("rpc.service"));
        assertEquals("echo", attrs.get("rpc.method"));
        assertFalse(attrs.containsKey("error.type"));
        assertEquals(1L, f.zabbix("soap.server.calls[" + EchoEndpoint.class.getName() + ",echo]"));
        assertEquals(1L, f.zabbix("soap.server.calls[]"));
    }

    @Test
    public void otherEndpointGivesItsClassNameAndInvoke() {
        start();

        Map<String, Object> attrs = request(invoke(adapter(null), new PlainEndpoint(), new Throwable[1]));

        assertEquals(PlainEndpoint.class.getName(), attrs.get("rpc.service"));
        assertEquals("invoke", attrs.get("rpc.method"));
        assertEquals(1L, f.zabbix("soap.server.calls[" + PlainEndpoint.class.getName() + ",invoke]"));
    }

    @Test
    public void endpointExceptionReachesTheCallerAndMarksTheServerSpanAndTheMetric() {
        start();
        IllegalStateException boom = new IllegalStateException("boom");
        Throwable[] thrown = new Throwable[1];

        Map<String, Object> attrs = request(invoke(adapter(boom),
            new MethodEndpoint(proxyBean(), echoMethod(), false), thrown));

        assertSame(boom, thrown[0]);
        assertEquals("java.lang.IllegalStateException", attrs.get("error.type"));
        assertEquals("echo", attrs.get("rpc.method"));
        assertEquals(1L, f.zabbix("soap.server.errors[" + EchoEndpoint.class.getName() + ",echo]"));
        assertEquals(1L, f.zabbix("soap.server.calls[" + EchoEndpoint.class.getName() + ",echo]"));
    }

    @Test
    public void withoutAServerSpanNoSpanIsBegunAndTheMetricIsStillFed() throws Exception {
        start();

        adapter(null).invoke(null, new MethodEndpoint(proxyBean(), echoMethod(), false));

        assertEquals(0, f.spans().size());
        assertEquals(1L, f.zabbix("soap.server.calls[" + EchoEndpoint.class.getName() + ",echo]"));
    }

    // client

    private final AtomicInteger wireCalls = new AtomicInteger();

    /** A template over an instrumented Spring {@code SimpleClientHttpRequest} (guard {@code http.client}). */
    private Object template(RuntimeException failure) {
        Object wire = f.instantiate(SIMPLE, new HttpHeaders(), "http://svc:8080/ws/echo", "POST",
            (Runnable) wireCalls::incrementAndGet);
        return f.instantiate(TEMPLATE, wire, failure);
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) {
        try {
            return target.getClass().getMethod(name, types).invoke(target, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException) {
                throw (RuntimeException) e.getCause();
            }
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object marshal(Object template, String uri, Object payload) {
        return call(template, "marshalSendAndReceive",
            new Class<?>[]{String.class, Object.class, WebServiceMessageCallback.class}, uri, payload, null);
    }

    private static Object sendAndReceive(Object template, String uri) {
        return call(template, "sendAndReceive",
            new Class<?>[]{String.class, WebServiceMessageCallback.class, WebServiceMessageExtractor.class},
            uri, null, null);
    }

    private static Object sendAndReceiveBoolean(Object template, String uri) {
        return call(template, "sendAndReceive",
            new Class<?>[]{String.class, WebServiceMessageCallback.class, WebServiceMessageCallback.class},
            uri, null, null);
    }

    private void inServer(Runnable body) {
        javax.servlet.Servlet servlet = (javax.servlet.Servlet) f.instantiate("com.example.http.TestServlet", body);
        f.clear();
        servlet.service(new TestRequest("GET", "/front"), new TestResponse(200));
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

    private Map<String, Object> onlyClientSpan() {
        List<TraceRecord> spans = clientSpans();
        assertEquals(f.spans().toString(), 1, spans.size());
        assertEquals("http", f.type(spans.get(0)));
        return f.attrs(spans.get(0));
    }

    @Test
    public void marshalSendAndReceiveOverASpringWireClientIsOneClientSpanWithThePayloadClass() {
        start(CLIENT_MODULES);
        Object template = template(null);
        Object[] result = new Object[1];

        inServer(() -> result[0] = marshal(template, URL, new EchoRequest()));

        assertTrue(result[0] instanceof SimpleClientHttpResponse);
        assertEquals(1, wireCalls.get());
        Map<String, Object> attrs = onlyClientSpan();
        assertEquals("http://svc:8080/ws/echo", attrs.get("url.full"));
        assertEquals("svc", attrs.get("server.address"));
        assertEquals(8080, attrs.get("server.port"));
        assertEquals("POST", attrs.get("http.request.method"));
        assertEquals("EchoRequest", attrs.get("rpc.method"));
        assertNull(attrs.get("error.type"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void sendAndReceiveAloneIsOneClientSpanWithoutRpcMethod() {
        start(CLIENT_MODULES);
        Object template = template(null);

        inServer(() -> sendAndReceive(template, URL));

        Map<String, Object> attrs = onlyClientSpan();
        assertEquals("http://svc:8080/ws/echo", attrs.get("url.full"));
        assertFalse(attrs.containsKey("rpc.method"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void theBooleanOverloadIsOneClientSpanWithoutRpcMethod() {
        start(CLIENT_MODULES);
        Object template = template(null);
        Object[] result = new Object[1];

        inServer(() -> result[0] = sendAndReceiveBoolean(template, URL));

        assertEquals(Boolean.TRUE, result[0]);
        Map<String, Object> attrs = onlyClientSpan();
        assertFalse(attrs.containsKey("rpc.method"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }

    @Test
    public void anExceptionOutOfTheCallReachesTheCallerAndMarksTheClientSpan() {
        start(CLIENT_MODULES);
        FaultException fault = new FaultException();
        Object template = template(fault);
        Throwable[] thrown = new Throwable[1];

        inServer(() -> {
            try {
                marshal(template, URL, new EchoRequest());
            } catch (RuntimeException e) {
                thrown[0] = e;
            }
        });

        assertSame(fault, thrown[0]);
        List<TraceRecord> spans = clientSpans();
        assertEquals(f.spans().toString(), 1, spans.size());
        assertEquals(FaultException.class.getName(), f.attrs(spans.get(0)).get("error.type"));
        assertTrue(spans.get(0).getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void aNonHttpUriOpensNoClientSpanAndTheInnerWireClientStaysSilent() {
        start(CLIENT_MODULES);
        Object template = template(null);

        inServer(() -> {
            marshal(template, "jms:queue?deliveryMode=1", new EchoRequest());
            sendAndReceive(template, null);
        });

        assertEquals(2, wireCalls.get());
        assertEquals(f.spans().toString(), 0, clientSpans().size());
        assertEquals(0L, f.zabbix("http.client.calls[]"));
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    // group switch

    private static final List<String> PROBES =
        Arrays.asList("SPRING_WS_ENDPOINT", "SPRING_WS_CLIENT", "SPRING_WS_CLIENT_MARSHAL");

    @Test
    public void probesAreInTheSoapGroup() {
        start();
        for (String p : PROBES) {
            assertEquals(p, "soap", f.fixture().sdefs().get(p).getGroup());
        }
    }

    @Test
    public void soapOffRegistersNoSpringWsProbeAndFeedsNoMetric() throws Exception {
        f = HttpDispatchFixture.start(CLIENT_MODULES, "soap.instrument", "no");

        for (String p : PROBES) {
            assertFalse(p, f.fixture().sdefs().containsKey(p));
        }
        adapter(null).invoke(null, new MethodEndpoint(proxyBean(), echoMethod(), false));
        assertNull(f.fixture().agent().getMetricStore().find("soap.server.request.duration"));
    }

    // hostile values

    /** Runs the adapter in a server request: the application outcome is unchanged; returns the Span attributes. */
    private Map<String, Object> hostileEndpoint(Object endpoint, Exception failure) {
        start();
        Throwable[] thrown = new Throwable[1];
        Map<String, Object> attrs = request(invoke(adapter(failure), endpoint, thrown));
        assertSame(failure, thrown[0]);
        assertFalse(f.fixture().module(HttpModule.class).serverActive());
        return attrs;
    }

    @Test
    public void getMethodThatThrowsLeavesTheOperationUnset() {
        IllegalStateException boom = new IllegalStateException("boom");
        Map<String, Object> attrs = hostileEndpoint(new MethodEndpoint(proxyBean(), echoMethod(), true), boom);

        assertFalse(attrs.containsKey("rpc.service"));
        assertFalse(attrs.containsKey("rpc.method"));
        assertEquals("java.lang.IllegalStateException", attrs.get("error.type"));
    }

    @Test
    public void getMethodOfAWrongTypeLeavesTheOperationUnset() {
        Map<String, Object> attrs = hostileEndpoint(new MethodEndpoint(proxyBean(), "echo", false), null);

        assertFalse(attrs.containsKey("rpc.service"));
        assertFalse(attrs.containsKey("rpc.method"));
    }

    @Test
    public void endpointWhoseObjectMethodsThrowGivesItsClassName() {
        Map<String, Object> attrs = hostileEndpoint(new FaultValues.HostileObject(), null);

        assertEquals(FaultValues.HostileObject.class.getName(), attrs.get("rpc.service"));
        assertEquals("invoke", attrs.get("rpc.method"));
    }

    @Test
    public void nullEndpointLeavesTheOperationUnset() {
        Map<String, Object> attrs = hostileEndpoint(null, null);

        assertFalse(attrs.containsKey("rpc.service"));
    }

    @Test
    public void payloadOfAnAnonymousClassOrNullGivesNoRpcMethod() {
        start(CLIENT_MODULES);
        Object template = template(null);
        Object[] results = new Object[2];

        inServer(() -> {
            results[0] = marshal(template, URL, new Object() { });
            results[1] = marshal(template, URL, null);
        });

        assertTrue(results[0] instanceof SimpleClientHttpResponse);
        assertTrue(results[1] instanceof SimpleClientHttpResponse);
        List<TraceRecord> spans = clientSpans();
        assertEquals(f.spans().toString(), 2, spans.size());
        for (TraceRecord span : spans) {
            assertFalse(f.attrs(span).containsKey("rpc.method"));
        }
    }

    @Test
    public void payloadWhoseObjectMethodsThrowGivesItsSimpleClassName() {
        start(CLIENT_MODULES);
        Object template = template(null);
        Object[] result = new Object[1];

        inServer(() -> result[0] = marshal(template, URL, new FaultValues.HostileObject()));

        assertTrue(result[0] instanceof SimpleClientHttpResponse);
        assertEquals("HostileObject", onlyClientSpan().get("rpc.method"));
    }

    @Test
    public void schemeIsMatchedWithoutRegardToCase() {
        start(CLIENT_MODULES);
        Object template = template(null);

        inServer(() -> sendAndReceive(template, "HTTPS://svc/ws/echo"));

        assertEquals("svc", onlyClientSpan().get("server.address"));
    }

    /**
     * Values no fixture signature can carry (a URI that is no {@code String}, hostile objects in every probe field):
     * every chain of the three Probes runs through, and no client request is left open.
     */
    @Test
    public void chainsTakeUnexpectedAndHostileValuesAndLeaveNoRequestOpen() {
        start(CLIENT_MODULES);
        HttpModule http = f.fixture().module(HttpModule.class);
        Map<String, Object> kinds = FaultValues.values(SpringWsModule.class.getName(),
            Collections.<String>emptyList());
        for (String sdef : PROBES) {
            for (Map.Entry<String, Object> kind : kinds.entrySet()) {
                for (int last : new int[]{SpyLib.ON_RETURN, SpyLib.ON_ERROR}) {
                    Map<String, Object> rec = new HashMap<String, Object>();
                    for (String field : new String[]{"EP", HttpModule.F_URL, "RPC_METHOD"}) {
                        rec.put(field, kind.getValue());
                    }
                    rec.put(HttpModule.F_EX, FaultValues.isHostile(kind.getKey())
                        ? new FaultValues.HostileThrowable() : new IllegalStateException());
                    rec.put("T", 1L);
                    f.fixture().run(sdef, rec, SpyLib.ON_ENTER, last, SpyLib.ON_SUBMIT);
                    assertFalse(sdef + " " + kind.getKey(), http.clientActive());
                }
            }
        }
    }
}
