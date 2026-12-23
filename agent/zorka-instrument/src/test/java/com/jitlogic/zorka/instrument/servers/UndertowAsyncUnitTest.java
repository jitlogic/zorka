package com.jitlogic.zorka.instrument.servers;

import com.example.http.AsyncRequest;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.ServletAsyncContract;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Servlet async on Undertow: {@code UNDERTOW_HTTP_2} on {@code Connectors.executeRootHandler} (key: the exchange;
 * skipped on the I/O thread), terminal event {@code HttpServerExchange.invokeExchangeCompleteListeners}, markers
 * {@code AsyncContextImpl.onAsyncTimeout} and {@code handleError}.
 */
public class UndertowAsyncUnitTest extends ServletAsyncContract {

    @Override
    protected String[] modules() {
        return new String[]{"http", "servers/undertow"};
    }

    @Override
    protected boolean registersAtStartAsync() {
        return true;
    }

    class Undertow extends Exchange {
        final Object exchange;
        final Object asyncContext;
        final Object servletRequest;

        Undertow(AsyncRequest req) {
            super(req);
            exchange = f.instantiate("io.undertow.server.HttpServerExchange", req, req.getResponse());
            asyncContext = f.instantiate("io.undertow.servlet.spec.AsyncContextImpl", exchange);
            servletRequest = f.instantiate("io.undertow.servlet.spec.HttpServletRequestImpl", exchange);
        }

        @Override
        public void startAsync() {
            super.startAsync();
            try {
                call(servletRequest, "startAsync");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        void root(final Runnable body, boolean ioThread) throws Exception {
            call(exchange, "state", ioThread, false);
            Object r = f.invokeStatic("io.undertow.server.Connectors", "executeRootHandler", servlet(() -> {
                if (body != null) {
                    body.run();
                }
                if (!req.isAsyncStarted()) {
                    endQuietly(); // a sync servlet request ends inside the dispatch
                }
            }), exchange);
            if (r instanceof Throwable) {
                throw new AssertionError("dispatch failed", (Throwable) r);
            }
        }

        void endQuietly() {
            try {
                call(exchange, "endExchange");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void dispatch(Runnable body) throws Exception {
            root(body, false);
        }

        @Override
        public void redispatch(Runnable body) throws Exception {
            req.asyncStarted(false);
            root(() -> {
                if (body != null) {
                    body.run();
                }
                req.asyncStarted(true); // ended by the terminal event, not by the redispatch
            }, false);
        }

        @Override
        public void startedFor(int reads) {
            try {
                call(exchange, "completeAfter", reads);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void terminal(Throwable error) throws Exception {
            call(exchange, "endExchange");
        }

        @Override
        public void timeoutMarker() throws Exception {
            call(asyncContext, "onAsyncTimeout");
        }

        @Override
        public void errorMarker(Throwable t) throws Exception {
            call(asyncContext, "handleError", t);
        }

        @Override
        public void abortMarker(java.io.IOException e) throws Exception {
            Object out = f.instantiate("io.undertow.servlet.spec.ServletOutputStreamImpl", exchange);
            call(out, "failWith", e);
            call(out, "flush");
        }
    }

    @Override
    protected Exchange exchange(AsyncRequest req) {
        return new Undertow(req);
    }

    @Test
    public void ioThreadPassBeginsNothing() throws Exception {
        Undertow x = (Undertow) exchange(request("/io"));
        x.root(null, true);
        assertTrue(describe(), f.spans().isEmpty());
        assertEquals(0L, calls(""));

        x.root(null, false);
        TraceRecord span = oneHttpSpan();
        assertEquals("/io", f.attrs(span).get("url.path"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    /** A request whose getter {@code broken} throws; it notes the headers asked for. */
    public static class BrokenRequest extends AsyncRequest {
        private final String broken;
        private final List<String> asked = new ArrayList<String>();

        BrokenRequest(String broken) {
            super("PUT", "/x", 200);
            header("User-Agent", "ua/1");
            this.broken = broken;
        }

        private <T> T check(String getter, T value) {
            if (getter.equals(broken)) {
                throw new IllegalStateException(getter);
            }
            return value;
        }

        @Override
        public String getMethod() {
            return check("method", super.getMethod());
        }

        @Override
        public String getRequestURI() {
            return check("uri", super.getRequestURI());
        }

        @Override
        public String getScheme() {
            return check("scheme", super.getScheme());
        }

        @Override
        public String getServerName() {
            return check("host", super.getServerName());
        }

        @Override
        public int getServerPort() {
            return check("port", super.getServerPort());
        }

        @Override
        public String getProtocol() {
            return check("protocol", super.getProtocol());
        }

        @Override
        public long getContentLengthLong() {
            return check("size", 17L);
        }

        @Override
        public String getHeader(String name) {
            asked.add(name);
            return check("header", super.getHeader(name));
        }
    }

    private Map<String, Object> served(BrokenRequest req) throws Exception {
        f.clear();
        ((Undertow) exchange(req)).root(null, false);
        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        return new HashMap<String, Object>(attrs);
    }

    @Test
    public void theServerFieldsOfAnExchangeAndAGetterThatThrowsLeavesOnlyItsOwnUnset() throws Exception {
        Map<String, Object> healthy = served(new BrokenRequest(null));
        assertEquals("PUT", healthy.get("http.request.method"));
        assertEquals("/x", healthy.get("url.path"));
        assertEquals(17L, healthy.get("http.request.body.size"));
        assertEquals("ua/1", healthy.get("user_agent.original"));

        String[][] getters = {{"method", "http.request.method"}, {"uri", "url.path"}, {"scheme", "url.scheme"},
            {"host", "server.address"}, {"port", "server.port"}, {"protocol", "network.protocol.version"},
            {"size", "http.request.body.size"}, {"header", "user_agent.original"}};
        for (String[] g : getters) {
            Map<String, Object> expected = new HashMap<String, Object>(healthy);
            assertNotNull(g[0], expected.remove(g[1]));
            assertEquals(g[0], expected, served(new BrokenRequest(g[0])));
        }
    }

    @Test
    public void everyContextHeaderOfAnExchangeIsAskedForOnce() throws Exception {
        BrokenRequest req = new BrokenRequest(null);
        served(req);
        List<String> asked = new ArrayList<String>(req.asked);
        asked.retainAll(Tracer.CTX_HEADERS);
        assertEquals(Tracer.CTX_HEADERS, new HashSet<String>(asked));
        assertEquals(Tracer.CTX_HEADERS.size(), asked.size());
    }

    @Test
    public void connectionClosedAtTheTerminalEventGivesOutcomeAbort() throws Exception {
        final Undertow x = (Undertow) pending("/stream");
        onOtherThread(() -> call(x.exchange, "connectionClosed"));

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("abort", attrs.get("zorka.http.async.outcome"));
        assertEquals("_OTHER", attrs.get("error.type"));
        assertEquals(1L, calls(""));
    }
}
