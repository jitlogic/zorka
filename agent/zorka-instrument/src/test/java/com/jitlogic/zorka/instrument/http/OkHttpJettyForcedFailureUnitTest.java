package com.jitlogic.zorka.instrument.http;

import com.example.jetty.HostileRequest11;
import com.example.jetty.HostileRequest12;
import com.example.jetty.HostileResult11;
import com.example.jetty.HostileResult12;
import com.example.okhttp.HostileChain;
import com.example.okhttp.HostileRequest;
import com.example.okhttp.HostileResponse;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.eclipse.jetty.http.HttpVersion;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.junit.Assert.*;

/**
 * The begin and end Probes of {@code http/okhttp} and {@code http/jetty-client} through the real dispatch
 * ({@link HttpDispatchFixture}), one instrumented fixture class each, with objects whose getters throw
 * ({@code InjectedFault}) wherever only the agent reads them: the call's result, exception and callback invocation are
 * as without the agent, and no client request stays open.
 */
public class OkHttpJettyForcedFailureUnitTest {

    private HttpDispatchFixture f;

    @Before
    public void setUp() {
        f = HttpDispatchFixture.start(new String[]{"http", "http/okhttp", "http/jetty-client"});
    }

    @After
    public void tearDown() {
        f.close();
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Throwable {
        Method m = target.getClass().getMethod(name, types);
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private void assertNothingOpen() {
        assertFalse(f.fixture().module(HttpModule.class).clientActive());
    }

    @Test
    public void okHttpExecuteGivesItsResponse() throws Throwable {
        HostileResponse resp = new HostileResponse();
        Object call = f.instantiate("okhttp3.internal.connection.RealCall", new HostileRequest(), resp, null);

        assertSame(resp, call(call, "execute", new Class<?>[0]));
        assertNothingOpen();
    }

    @Test
    public void okHttpExecuteThrowsItsException() throws Throwable {
        IOException refused = new IOException("refused");
        Object call = f.instantiate("okhttp3.internal.connection.RealCall", new HostileRequest(), null, refused);

        try {
            call(call, "execute", new Class<?>[0]);
            fail();
        } catch (IOException e) {
            assertSame(refused, e);
        }
        assertNothingOpen();
    }

    @Test
    public void okHttpEnqueueCallsTheCallback() throws Throwable {
        List<Object> calls = new ArrayList<Object>();
        okhttp3.Callback cb = (okhttp3.Callback) f.instantiate("com.example.okhttp.RecordingCallback", calls);
        HostileResponse resp = new HostileResponse();
        okhttp3.Call call = (okhttp3.Call) f.instantiate("okhttp3.internal.connection.RealCall", new HostileRequest(),
            resp, null);
        IOException refused = new IOException("refused");
        okhttp3.Call failing = (okhttp3.Call) f.instantiate("okhttp3.internal.connection.RealCall",
            new HostileRequest(), null, refused);

        call.enqueue(cb);
        failing.enqueue(cb);

        assertEquals(2, calls.size());
        assertSame(resp, calls.get(0));
        assertSame(refused, calls.get(1));
        assertNothingOpen();
    }

    @Test
    public void okHttpAttemptGivesItsResult() throws Throwable {
        Object bridge = f.instantiate("okhttp3.internal.http.BridgeInterceptor");
        HostileChain chain = new HostileChain();

        okhttp3.Response r = (okhttp3.Response) call(bridge, "intercept",
            new Class<?>[]{okhttp3.Interceptor.Chain.class}, chain);

        assertEquals(200, r.code());
        assertNotNull(chain.proceeded);
        assertNull(chain.proceeded.header("traceparent"));
        assertNothingOpen();
    }

    @Test
    public void jetty12SendGivesItsResponseOrException() throws Throwable {
        org.eclipse.jetty.client.transport.HttpResponse resp =
            new org.eclipse.jetty.client.transport.HttpResponse(200, HttpVersion.HTTP_1_1);
        Object ok = f.instantiate(HostileRequest12.class.getName(), resp);
        Object failing = f.instantiate(HostileRequest12.class.getName(), (Object) null);

        assertSame(resp, call(ok, "send", new Class<?>[0]));
        try {
            call(failing, "send", new Class<?>[0]);
            fail();
        } catch (ExecutionException e) {
            assertEquals("refused", e.getCause().getMessage());
        }
        assertNothingOpen();
    }

    @Test
    public void jetty11SendGivesItsResponse() throws Throwable {
        org.eclipse.jetty.client.HttpResponse resp = new org.eclipse.jetty.client.HttpResponse(200, HttpVersion.HTTP_1_1);
        Object ok = f.instantiate(HostileRequest11.class.getName(), resp);

        assertSame(resp, call(ok, "send", new Class<?>[0]));
        assertNothingOpen();
    }

    @Test
    public void jetty12ListenerIsNotified() throws Throwable {
        final List<Object> results = new ArrayList<Object>();
        org.eclipse.jetty.client.Response.CompleteListener listener = results::add;
        Object req = f.instantiate(HostileRequest12.class.getName(), (Object) null);
        call(req, "send", new Class<?>[]{org.eclipse.jetty.client.Response.CompleteListener.class}, listener);
        Object listeners = f.instantiate("org.eclipse.jetty.client.transport.ResponseListeners", listener);
        HostileResult12 result = new HostileResult12();

        call(listeners, "notifyComplete", new Class<?>[]{org.eclipse.jetty.client.Result.class}, result);

        assertEquals(Collections.<Object>singletonList(result), results);
        assertNothingOpen();
    }

    @Test
    public void jetty11ListenerIsNotified() throws Throwable {
        final List<Object> results = new ArrayList<Object>();
        org.eclipse.jetty.client.api.Response.CompleteListener listener = results::add;
        Object req = f.instantiate(HostileRequest11.class.getName(), (Object) null);
        call(req, "send", new Class<?>[]{org.eclipse.jetty.client.api.Response.CompleteListener.class}, listener);
        Object notifier = f.instantiate("org.eclipse.jetty.client.ResponseNotifier");
        HostileResult11 result = new HostileResult11();

        call(notifier, "notifyComplete", new Class<?>[]{List.class, org.eclipse.jetty.client.api.Result.class},
            Collections.singletonList(listener), result);

        assertEquals(Collections.<Object>singletonList(result), results);
        assertNothingOpen();
    }
}
