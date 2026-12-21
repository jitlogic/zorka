package com.jitlogic.zorka.instrument.servers;

import com.example.http.AsyncRequest;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.ServletAsyncContract;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * Servlet async on Jetty 9 to 11: {@code JETTY_HTTP} on {@code ServletHandler.doHandle} (key: the base Request),
 * terminal event {@code HttpChannelState.completed}, markers {@code onTimeout}, {@code onError}, {@code asyncError}.
 */
public class JettyAsyncUnitTest extends ServletAsyncContract {

    @Override
    protected String[] modules() {
        return new String[]{"http", "servers/jetty"};
    }

    @Override
    protected boolean recycling() {
        return true;
    }

    @Override
    protected Exchange exchange(AsyncRequest req) {
        return new Exchange(req) {
            private final Object state = req.channelState(
                f.instantiate("org.eclipse.jetty.server.HttpChannelState", req)).getHttpChannelState();

            private void doHandle(Runnable body) throws Exception {
                Object handler = f.instantiate("org.eclipse.jetty.servlet.ServletHandler", servlet(body));
                call(handler, "doHandle", req.getRequestURI(), req, req, req.getResponse());
            }

            @Override
            public void dispatch(Runnable body) throws Exception {
                doHandle(body);
            }

            @Override
            public void redispatch(Runnable body) throws Exception {
                req.asyncStarted(false).dispatcherType("ASYNC");
                doHandle(body);
            }

            @Override
            public void terminal(Throwable error) throws Exception {
                call(state, "completed", error);
            }

            @Override
            public void timeoutMarker() throws Exception {
                call(state, "onTimeout");
            }

            @Override
            public void errorMarker(Throwable t) throws Exception {
                call(state, "onError", t);
            }

            @Override
            public void abortMarker(java.io.IOException e) throws Exception {
                call(f.instantiate("org.eclipse.jetty.server.HttpChannel", req), "abort", e);
            }
        };
    }

    @Test
    public void throwingDispatchEndsAtCompletedAfterJettysErrorDispatch() throws Exception {
        AsyncRequest req = request("/fail");
        Exchange x = exchange(req);
        try {
            x.dispatch(() -> {
                throw new IllegalStateException("handler failed");
            });
            fail("the dispatch throws");
        } catch (IllegalStateException e) {
            // as Jetty's HttpChannel sees it
        }
        assertEquals("no terminal event yet", 0L, calls(""));
        req.dispatcherType("ERROR").getResponse().setStatus(500);
        x.dispatch(ServletAsyncContract::work); // the error page
        x.terminal(null);

        TraceRecord span = oneHttpSpan();
        assertEquals(describe(), 1, f.spans().size());
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("500", attrs.get("http.response.status_code"));
        assertEquals(IllegalStateException.class.getName(), attrs.get("error.type"));
        assertNull(attrs.get("zorka.http.async.outcome"));
        assertEquals(1L, calls("GET,(unmatched),500"));
        assertEquals(0.0, active(), 0.0);
    }

    private static void sendError(Object state, boolean on) {
        try {
            call(state, "setSendError", on);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void sendErrorDispatchEndsAtCompletedAfterJettysErrorDispatch() throws Exception {
        AsyncRequest req = request("/nope");
        Exchange x = exchange(req);
        Object state = req.getHttpChannelState();
        x.dispatch(() -> { // sendError(404): the dispatch returns, Jetty runs the ERROR dispatch afterwards
            req.getResponse().setStatus(404);
            sendError(state, true);
        });
        assertEquals("no terminal event yet", 0L, calls(""));
        sendError(state, false); // the channel takes the SEND_ERROR action
        req.dispatcherType("ERROR");
        x.dispatch(ServletAsyncContract::work); // the error page
        x.terminal(null);

        TraceRecord span = oneHttpSpan();
        assertEquals(describe(), 1, f.spans().size());
        Map<String, Object> attrs = f.attrs(span);
        assertEquals("404", attrs.get("http.response.status_code"));
        assertNull(attrs.get("error.type"));
        assertNull(attrs.get("zorka.http.async.outcome"));
        assertEquals(1L, calls("GET,(unmatched),404"));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void errorDispatchOfAnAsyncRequestMakesNoAsyncChildSpan() throws Exception {
        final Exchange x = pending("/async/error");
        onOtherThread(() -> {
            x.errorMarker(new IllegalStateException("boom"));
            x.req.asyncStarted(false).dispatcherType("ERROR").getResponse().setStatus(500);
            x.dispatch(ServletAsyncContract::work); // Jetty's error page
            x.terminal(null);
        });

        oneHttpSpan();
        assertEquals(describe(), 1, f.spans().size());
        assertEquals(1L, calls(""));
    }
}
