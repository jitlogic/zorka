package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.HttpDispatchFixture;
import org.eclipse.jetty.http.HttpVersion;
import org.junit.After;
import org.junit.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The matchers of {@code http/jetty-client} through the real dispatch ({@link HttpDispatchFixture}) on classes named
 * and shaped as Jetty 11's and 12's: {@code send()} and {@code send(listener)} of both {@code Request} interfaces,
 * 11's private {@code ResponseNotifier.notifyComplete(listener, result)} (reached through the public {@code List}
 * overload) and 12's static {@code ResponseListeners.notifyComplete(listener, result)}.
 */
public class JettyClientModuleDispatchUnitTest {

    private HttpDispatchFixture f;

    @After
    public void tearDown() {
        if (f != null) {
            f.close();
        }
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Throwable {
        Method m = target.getClass().getMethod(name, types);
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private TraceRecord onlySpan() {
        List<TraceRecord> spans = f.spans();
        assertEquals(spans.toString(), 1, spans.size());
        return spans.get(0);
    }

    @Test
    public void jetty12SyncSendIsOneClientSpan() throws Throwable {
        f = HttpDispatchFixture.start(new String[]{"http", "http/jetty-client"});
        Object req = f.instantiate("org.eclipse.jetty.client.transport.HttpRequest",
            new org.eclipse.jetty.client.transport.HttpConversation(), "GET", "http://svc:8080/a",
            new org.eclipse.jetty.client.transport.HttpResponse(200, HttpVersion.HTTP_2));

        call(req, "send", new Class<?>[0]);

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("http://svc:8080/a", attrs.get("url.full"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("2", attrs.get("network.protocol.version"));
        assertNotNull(((org.eclipse.jetty.client.Request) req).getHeaders().get("traceparent"));
    }

    @Test
    public void jetty11SyncSendIsOneClientSpan() throws Throwable {
        f = HttpDispatchFixture.start(new String[]{"http", "http/jetty-client"});
        Object req = f.instantiate("org.eclipse.jetty.client.HttpRequest",
            new org.eclipse.jetty.client.HttpConversation(), "POST", "http://svc:8080/a",
            new org.eclipse.jetty.client.HttpResponse(201, HttpVersion.HTTP_1_1));

        call(req, "send", new Class<?>[0]);

        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("201", attrs.get("http.response.status_code"));
        assertEquals("POST", attrs.get("http.request.method"));
    }

    @Test
    public void jetty12SendWithAListenerEndsAtTheStaticNotification() throws Throwable {
        f = HttpDispatchFixture.start(new String[]{"http", "http/jetty-client"});
        org.eclipse.jetty.client.Request req = (org.eclipse.jetty.client.Request) f.instantiate(
            "org.eclipse.jetty.client.transport.HttpRequest", new org.eclipse.jetty.client.transport.HttpConversation(),
            "GET", "http://svc:8080/a", null);
        final boolean[] done = new boolean[1];
        org.eclipse.jetty.client.Response.CompleteListener listener = r -> done[0] = true;

        req.send(listener);
        assertTrue("open until notified", f.spans().isEmpty());
        Object listeners = f.instantiate("org.eclipse.jetty.client.transport.ResponseListeners", listener);
        call(listeners, "notifyComplete", new Class<?>[]{org.eclipse.jetty.client.Result.class},
            new org.eclipse.jetty.client.Result(req,
                new org.eclipse.jetty.client.transport.HttpResponse(503, HttpVersion.HTTP_1_1), null));

        assertTrue("the listener ran", done[0]);
        Map<String, Object> attrs = f.attrs(onlySpan());
        assertEquals("503", attrs.get("http.response.status_code"));
        assertEquals("CLIENT", attrs.get("span.kind"));
        assertEquals(1L, f.zabbix("http.client.calls[GET,svc,503]"));
    }

    @Test
    public void jetty11SendWithAListenerEndsAtThePrivateNotificationOnly() throws Throwable {
        f = HttpDispatchFixture.start(new String[]{"http", "http/jetty-client"});
        org.eclipse.jetty.client.api.Request req = (org.eclipse.jetty.client.api.Request) f.instantiate(
            "org.eclipse.jetty.client.HttpRequest", new org.eclipse.jetty.client.HttpConversation(), "GET",
            "http://svc:8080/a", null);
        final boolean[] done = new boolean[1];
        org.eclipse.jetty.client.api.Response.CompleteListener listener = r -> done[0] = true;

        req.send(listener);
        assertTrue(f.spans().isEmpty());
        Object notifier = f.instantiate("org.eclipse.jetty.client.ResponseNotifier");
        call(notifier, "notifyComplete", new Class<?>[]{List.class, org.eclipse.jetty.client.api.Result.class},
            Collections.singletonList(listener), new org.eclipse.jetty.client.api.Result(req,
                new org.eclipse.jetty.client.HttpResponse(200, HttpVersion.HTTP_1_1), null));

        assertTrue(done[0]);
        assertEquals("200", f.attrs(onlySpan()).get("http.response.status_code"));
        assertEquals(1L, f.zabbix("http.client.calls[]"));
    }
}
