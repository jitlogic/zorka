package com.jitlogic.zorka.instrument.servers;

import com.example.http.AsyncRequest;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.ServletAsyncContract;
import org.junit.Test;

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

    @Test
    public void connectionClosedAtTheTerminalEventGivesOutcomeAbort() throws Exception {
        final Undertow x = (Undertow) pending("/stream");
        onOtherThread(() -> call(x.exchange, "connectionClosed"));

        java.util.Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("abort", attrs.get("zorka.http.async.outcome"));
        assertEquals("_OTHER", attrs.get("error.type"));
        assertEquals(1L, calls(""));
    }
}
