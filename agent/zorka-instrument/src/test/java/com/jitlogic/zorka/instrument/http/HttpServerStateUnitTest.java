package com.jitlogic.zorka.instrument.http;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.http.fake.FakeServlet;
import com.jitlogic.zorka.instrument.http.fake.FakeServletRequest;
import com.jitlogic.zorka.instrument.http.fake.HookResponse;
import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Server request state at chain level ({@code SERVLET_HTTP}): the setters, routes and errors reach the server Span
 * and the metric labels. The hook of {@link HookResponse} runs on the request thread while the request is open.
 */
public class HttpServerStateUnitTest {

    private InstrumentFixture fixture;
    private HttpModule http;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().tracer(true).modules("http").prop("http.error.codes", "503").start();
        http = fixture.module(HttpModule.class);
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    private Map<String, Object> call(String uri, int status, Runnable hook, Throwable ex) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest(uri, "GET", null));
        rec.put("RESP", new HookResponse(status, hook));
        if (ex != null) {
            rec.put("EX", ex);
            return fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_ERROR, SpyLib.ON_SUBMIT);
        }
        return fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    private Map<String, Object> attrs() {
        return fixture.traceAttrs();
    }

    @Test
    public void threadSettersReachTheServerSpanAndTheRouteLabel() {
        call("/a/7", 200, () -> {
            http.setServerAttr("app.x", "1");
            http.setServerRoute("/a/{id}");
        }, null);

        assertEquals(attrs().toString(), "1", attrs().get("app.x"));
        assertEquals("/a/{id}", attrs().get("http.route"));
        assertEquals(1L, fixture.zabbix("http.server.calls[GET,/a/{id},200]"));
        assertEquals(0L, fixture.zabbix("http.server.calls[GET,(unmatched),200]"));
    }

    @Test
    public void openRequestKeepsNoFieldThatOnlyItsBeginReads() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("THIS", new FakeServlet());
        rec.put("REQ", new FakeServletRequest("/a/7", "GET", null));
        rec.put("RESP", new HookResponse(200, null));

        rec = fixture.run("SERVLET_HTTP", rec, SpyLib.ON_ENTER);

        for (String f : new String[] { "SCHEME", "HOST", "PORT", "PEER", "PROTO", "UA", "REQ_SIZE" }) {
            assertFalse(f, rec.containsKey(f));
        }
        assertEquals("GET", rec.get("METHOD"));
        assertEquals("/a/7", rec.get("URI"));
        assertEquals("10.1.2.3", attrs().get("client.address"));
    }

    @Test
    public void withoutRouteNoAttributeAndUnmatchedLabel() {
        call("/b", 200, null, null);

        assertFalse(attrs().containsKey("http.route"));
        assertEquals(1L, fixture.zabbix("http.server.calls[GET,(unmatched),200]"));
    }

    @Test
    public void nullRouteChangesNothing() {
        call("/a/7", 200, () -> {
            http.setServerRoute("/a/{id}");
            http.setServerRoute(null);
        }, null);

        assertEquals("/a/{id}", attrs().get("http.route"));
    }

    @Test
    public void processorsReadTheirFields() {
        call("/a/7", 200, () -> {
            Map<String, Object> r = new HashMap<String, Object>();
            r.put("V", "v1");
            r.put("R", "/a/{x}");
            r.put("E", "Handled");
            http.serverAttr("app.v", "V").process(r);
            http.serverRoute("R").process(r);
            http.serverError("E").process(r);
        }, null);

        assertEquals("v1", attrs().get("app.v"));
        assertEquals("/a/{x}", attrs().get("http.route"));
        assertEquals("Handled", attrs().get("error.type"));
    }

    @Test
    public void handledErrorStringIsTheErrorType() {
        Map<String, Object> rec = call("/a", 200, () -> http.setServerError("Handled"), null);

        assertEquals("Handled", attrs().get("error.type"));
        assertEquals("Handled", rec.get(Spy.ERROR_TYPE));
        assertEquals(1L, fixture.zabbix("http.server.errors[GET,(unmatched),200]"));
    }

    @Test
    public void handledThrowableGivesClassAndMessage() {
        call("/a", 200, () -> http.setServerError(new IllegalArgumentException("bad id")), null);

        assertEquals("java.lang.IllegalArgumentException", attrs().get("error.type"));
        assertEquals("bad id", attrs().get("exception.message"));
    }

    @Test
    public void exceptionOfTheDispatchIsTheError() {
        call("/a", 500, null, new IllegalStateException("boom"));

        assertEquals("java.lang.IllegalStateException", attrs().get("error.type"));
        assertEquals("boom", attrs().get("exception.message"));
        assertEquals("500", attrs().get("http.response.status_code"));
        assertEquals(1L, fixture.zabbix("http.server.errors[GET,(unmatched),500]"));
    }

    @Test
    public void statusInErrorCodesIsTheErrorType() {
        call("/a", 503, null, null);

        assertEquals("503", attrs().get("error.type"));
        assertEquals(1L, fixture.zabbix("http.server.errors[GET,(unmatched),503]"));
    }

    @Test
    public void keyedSetterFromAnotherThreadAfterServerKey() throws Exception {
        final Object key = new Object();
        call("/a", 200, () -> {
            http.serverKey(key);
            Thread t = new Thread(() -> {
                http.setServerAttr(key, "app.keyed", "k");
                http.setServerRoute(key, "/keyed");
                http.setServerAttr("app.unbound", "u");
            });
            t.start();
            try {
                t.join();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }, null);

        assertEquals("k", attrs().get("app.keyed"));
        assertEquals("/keyed", attrs().get("http.route"));
        assertNull("other thread is not bound", attrs().get("app.unbound"));
        assertFalse("key removed at the terminal event", http.serverOpen(key));
        assertEquals(0, http.registry().size());
    }

    @Test
    public void serverActiveOnlyWhileTheRequestIsOpen() {
        final boolean[] seen = new boolean[1];
        assertFalse(http.serverActive());
        call("/a", 200, () -> seen[0] = http.serverActive(), null);

        assertTrue(seen[0]);
        assertFalse(http.serverActive());
    }

    /** An application exception whose {@code getMessage} throws. */
    static class FaultyException extends RuntimeException {
        @Override
        public String getMessage() {
            throw new InjectedFault("FaultyException.getMessage");
        }
    }

    @Test
    public void forcedFailureInTheErrorStillEndsTheRequestAndTheNextOneRuns() {
        call("/f", 500, null, new FaultyException());

        assertEquals(FaultyException.class.getName(), attrs().get("error.type"));
        assertNull(attrs().get("exception.message"));
        assertEquals(0L, http.activeRequests());
        assertFalse(http.serverActive());

        call("/g", 200, null, null);
        assertEquals("/g", attrs().get("url.path"));
        assertEquals(2L, fixture.zabbix("http.server.calls[]"));
        assertEquals(0L, http.activeRequests());
    }

    @Test
    public void recursiveGetMessageLeavesOnlyTheMessageOut() {
        call("/f", 500, null, new RuntimeException() {
            @Override
            public String getMessage() {
                return getMessage(); // a StackOverflowError, not a RuntimeException
            }
        });

        assertNotNull(attrs().get("error.type"));
        assertNull(attrs().get("exception.message"));
        assertEquals(0L, http.activeRequests());
        assertFalse(http.serverActive());
    }

    @Test
    public void settersWithoutARequestDoNothing() {
        http.setServerAttr("app.x", "1");
        http.setServerRoute("/x");
        http.setServerError("E");
        http.setServerAttr(new Object(), "app.x", "1");
        call("/a", 200, null, null);

        assertNull(attrs().get("app.x"));
        assertNull(attrs().get("http.route"));
        assertNull(attrs().get("error.type"));
    }

    @Test
    public void syncRequestDoesNotTouchTheRegistry() {
        call("/a", 200, () -> http.setServerAttr("app.x", "1"), null);

        assertEquals(0, http.registry().size());
        assertEquals(0L, http.activeRequests());
    }
}
