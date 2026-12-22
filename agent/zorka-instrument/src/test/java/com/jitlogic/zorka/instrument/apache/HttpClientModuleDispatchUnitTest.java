package com.jitlogic.zorka.instrument.apache;

import com.example.apache.Outcome;
import com.example.apache.Request;
import com.example.http.Outer;
import com.example.http.Wire;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.apache.fake.ApacheFakes;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.test.support.FaultValues;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The begin Probes of {@code apache/httpclient} through the real dispatch ({@link HttpDispatchFixture}): the matchers
 * find the methods of classes named and shaped as the libraries' (the descriptors, the superclass), and a Probe whose
 * getters all throw leaves the call's result and exception as they are and no request open.
 */
public class HttpClientModuleDispatchUnitTest {

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private void start() {
        f = HttpDispatchFixture.start(new String[]{"http", "apache/httpclient"});
    }

    private static Object call(Object target, String name, Object... args) throws Throwable {
        for (Method m : target.getClass().getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == args.length) {
                m.setAccessible(true);
                try {
                    return m.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new AssertionError("no method " + name + " in " + target.getClass());
    }

    private TraceRecord onlySpan() {
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    private Object hc4Host(boolean hostile) throws Exception {
        return Class.forName("org.apache.http.HttpHost").getConstructor(boolean.class).newInstance(hostile);
    }

    private Object hc5Host(boolean hostile) throws Exception {
        return Class.forName("org.apache.hc.core5.http.HttpHost").getConstructor(boolean.class).newInstance(hostile);
    }

    @Test
    public void hc4DoExecuteOfASubclassIsOneClientSpan() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.http.impl.client.InternalHttpClient");

        call(client, "doExecute", hc4Host(false), new Request(false), new Outcome(false, null));

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("http://svc:8080/a", attrs.get("url.full"));
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    @Test
    public void hc4DirectorsPrivateTryExecuteWritesTheContextIntoTheRoutedRequest() throws Throwable {
        start();
        final Object director = f.instantiate("org.apache.http.impl.client.DefaultRequestDirector");
        Request request = new Request(false);
        final Object routed = new org.apache.http.impl.client.RoutedRequest(request);
        Outer outer = (Outer) f.instantiate("com.example.http.OuterClient", (Wire) (headers, url) -> {
            try {
                call(director, "tryExecute", routed, null);
            } catch (Throwable t) {
                throw new AssertionError(t);
            }
            return 200;
        });

        outer.executeNoHeaders("http://svc:8080/a", 1, null);

        TraceRecord span = onlySpan();
        assertEquals(request.headers.toString(), 1, request.headers.size());
        assertTrue(request.headers.get(0), request.headers.get(0).startsWith("traceparent="));
        assertEquals(span.getMarker().getDstate().getSpanIdHex(), request.headers.get(0).split("-")[2]);
    }

    @Test
    public void hc5DoExecuteOfASubclassIsOneClientSpan() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.hc.client5.http.impl.classic.InternalHttpClient");

        call(client, "doExecute", hc5Host(false), new Request(false), new Outcome(false, null));

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("http://svc:8080/a", attrs.get("url.full"));
        assertEquals("200", attrs.get("http.response.status_code"));
    }

    @Test
    public void hc5AsyncBeginAndFutureEndMatchTheLibrariesShapes() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.hc.client5.http.impl.async.InternalAbstractHttpAsyncClient");
        Object future = f.instantiate("org.apache.hc.core5.concurrent.BasicFuture");
        Object scope = new com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Scope(
            new com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Request("GET", "http", "svc:8080", "/a"), future,
            new com.jitlogic.zorka.instrument.apache.fake.ApacheFakes.Hc5Host("http", "svc", 8080));

        call(client, "executeImmediate", null, null, scope, null, null);
        assertTrue("open until the future ends", f.spans().isEmpty());
        assertEquals(Boolean.TRUE, call(future, "completed", "result"));
        assertEquals(Boolean.FALSE, call(future, "completed", "again"));

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("http://svc:8080/a", attrs.get("url.full"));
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc]"));
    }

    @Test
    public void hc4AsyncBeginAndFutureFailureMatchTheLibrariesShapes() throws Throwable {
        start();
        Object exec = f.instantiate("org.apache.http.impl.nio.client.MainClientExec");
        Object future = f.instantiate("org.apache.http.concurrent.BasicFuture");
        Object handler = Class.forName("org.apache.http.impl.nio.client.DefaultClientExchangeHandlerImpl")
            .getConstructor(Object.class).newInstance(future);
        Object state = Class.forName("org.apache.http.impl.nio.client.InternalState").newInstance();

        call(exec, "prepare", hc4Host(false), new Request(false), state, handler, null);
        assertTrue(f.spans().isEmpty());
        call(future, "failed", new IOException("refused"));

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("http://svc:8080/a", attrs.get("url.full"));
        assertEquals("java.io.IOException", attrs.get("error.type"));
    }

    @Test
    public void hc5H2ExecHopsAreAttemptsAndTheFirstHopGetsTheContext() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.hc.client5.http.impl.async.InternalAbstractHttpAsyncClient");
        Object exec = f.instantiate("org.apache.hc.client5.http.impl.async.H2AsyncMainClientExec");
        Object future = f.instantiate("org.apache.hc.core5.concurrent.BasicFuture");
        ApacheFakes.Hc5Request orig = new ApacheFakes.Hc5Request("GET", "http", "svc:8080", "/redirect");
        Object scope = new ApacheFakes.Hc5Scope(orig, future, new ApacheFakes.Hc5Host("http", "svc", 8080));
        // the first hop is a copy made before executeImmediate, the second one is copied from the injected original
        ApacheFakes.Hc5Request hop1 = new ApacheFakes.Hc5Request("GET", "http", "svc:8080", "/redirect");
        ApacheFakes.Hc5Request hop2 = new ApacheFakes.Hc5Request("GET", "http", "svc:8080", "/delay");

        call(client, "executeImmediate", hop1, null, scope, null, null);
        call(exec, "execute", hop1, null, scope, null, null);
        hop2.header("traceparent", orig.value("traceparent"));
        call(exec, "execute", hop2, null, scope, null, null);
        call(future, "completed", "result");

        TraceRecord span = onlySpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals(1, attrs.get("http.request.resend_count"));
        assertNull("the span's own context is no link", attrs.get("zorka.links"));
        assertNotNull("the first hop gets the context", hop1.value("traceparent"));
        assertEquals(orig.value("traceparent"), hop1.value("traceparent"));
        assertEquals(1, hop2.headers.size());
    }

    @Test
    public void hc5MinimalClientExecuteBeginsAKeyedRequestEndedByItsFuture() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.hc.client5.http.impl.async.MinimalHttpAsyncClient");
        Object future = f.instantiate("org.apache.hc.core5.concurrent.BasicFuture");
        ApacheFakes.Hc5Request req = new ApacheFakes.Hc5Request("POST", "https", "svc:8443", "/a");

        call(client, "execute", new ApacheFakes.Hc5ExchangeHandler(new ApacheFakes.Hc5Producer(req),
            new ApacheFakes.MinimalCallback(future)), null, null);
        assertTrue("open until the future ends", f.spans().isEmpty());
        assertNotNull("injected before any I/O", req.value("traceparent"));
        call(future, "completed", "result");

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("https://svc:8443/a", attrs.get("url.full"));
        assertEquals("POST", attrs.get("http.request.method"));
    }

    // forced failure

    @Test
    public void hc4DoExecuteThrowingAHostileExceptionStillSubmitsItsSpan() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.http.impl.client.InternalHttpClient");
        Throwable boom = new FaultValues.HostileThrowable();
        try {
            call(client, "doExecute", hc4Host(false), new Request(false), new Outcome(false, boom));
            fail();
        } catch (FaultValues.HostileThrowable e) {
            assertSame(boom, e);
        }

        TraceRecord span = onlySpan();
        String className = FaultValues.HostileThrowable.class.getName();
        assertEquals(className, f.attrs(span).get("error.type"));
        SymbolicException exception = (SymbolicException) span.getException();
        assertEquals(className, f.fixture().symbols().symbolName(exception.getClassId()));
        assertNull(exception.getMessage());
        assertEquals(0, exception.getStackTrace().length);
        assertNull(exception.getCause());
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void hc4DoExecuteWithHostileObjectsReturnsItsResultAndLeavesNothingOpen() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.http.impl.client.InternalHttpClient");
        Object result = call(client, "doExecute", hc4Host(true), new Request(true), new Outcome(true, null));

        assertEquals("org.apache.http.client.methods.CloseableHttpResponse", result.getClass().getName());
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void hc4DoExecuteWithHostileObjectsRethrowsTheAppsException() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.http.impl.client.InternalHttpClient");
        IOException boom = new IOException("refused");
        try {
            call(client, "doExecute", hc4Host(true), new Request(true), new Outcome(true, boom));
            fail();
        } catch (IOException e) {
            assertSame(boom, e);
        }
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void hc5DoExecuteWithHostileObjectsReturnsItsResultAndRethrows() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.hc.client5.http.impl.classic.InternalHttpClient");
        Object result = call(client, "doExecute", hc5Host(true), new Request(true), new Outcome(true, null));
        assertEquals("org.apache.hc.client5.http.impl.classic.CloseableHttpResponse", result.getClass().getName());

        IOException boom = new IOException("refused");
        try {
            call(client, "doExecute", hc5Host(true), new Request(true), new Outcome(true, boom));
            fail();
        } catch (IOException e) {
            assertSame(boom, e);
        }
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void asyncBeginsWithHostileObjectsRunAndOpenNothing() throws Throwable {
        start();
        Object client = f.instantiate("org.apache.hc.client5.http.impl.async.InternalAbstractHttpAsyncClient");
        final boolean[] ran = new boolean[1];
        call(client, "executeImmediate", new Request(true), null, new Object() {
            public Object getOriginalRequest() {
                throw new com.jitlogic.zorka.instrument.test.support.InjectedFault("scope");
            }
        }, null, (Runnable) () -> ran[0] = true);
        assertTrue(ran[0]);

        Object exec = f.instantiate("org.apache.http.impl.nio.client.MainClientExec");
        ran[0] = false;
        call(exec, "prepare", hc4Host(true), new Request(true),
            Class.forName("org.apache.http.impl.nio.client.InternalState").newInstance(),
            Class.forName("org.apache.http.impl.nio.client.DefaultClientExchangeHandlerImpl")
                .getConstructor(Object.class).newInstance(new Object[]{null}), (Runnable) () -> ran[0] = true);
        assertTrue(ran[0]);

        Object future = f.instantiate("org.apache.hc.core5.concurrent.BasicFuture");
        assertEquals(Boolean.TRUE, call(future, "failed", new IOException("x")));
        assertTrue("no request was opened: " + f.spans(), f.spans().isEmpty());
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }
}
