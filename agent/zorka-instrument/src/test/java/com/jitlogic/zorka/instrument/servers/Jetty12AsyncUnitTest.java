package com.jitlogic.zorka.instrument.servers;

import com.example.http.AsyncRequest;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.ServletAsyncContract;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.Collection;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * Servlet async on Jetty 12, ee10 and ee11: {@code JETTY12_HTTP} on {@code ServletChannel.handle} (key: the servlet
 * API request), the {@code async} child Span at {@code dispatchAsync}, terminal event
 * {@code ServletChannelState.completed}, markers {@code onTimeout}, {@code onError}, {@code asyncError}.
 */
@RunWith(Parameterized.class)
public class Jetty12AsyncUnitTest extends ServletAsyncContract {

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> packages() {
        return Arrays.asList(new Object[]{"ee10"}, new Object[]{"ee11"});
    }

    private final String pkg;

    public Jetty12AsyncUnitTest(String ee) {
        this.pkg = "org.eclipse.jetty." + ee + ".servlet.";
    }

    @Override
    protected String[] modules() {
        return new String[]{"http", "servers/jetty"};
    }

    @Override
    protected boolean registersAtStartAsync() {
        return true;
    }

    /** One request on a channel; {@code handle()} runs the servlet body of the current call. */
    class Channel extends Exchange {
        private volatile Runnable body;
        final Object channel;
        final Object state;

        Channel(AsyncRequest req) {
            this(req, req.getResponse());
        }

        Channel(AsyncRequest req, Object response) {
            super(req);
            channel = f.instantiate(pkg + "ServletChannel", servlet(() -> {
                if (body != null) {
                    body.run();
                }
            }), req, response);
            state = f.instantiate(pkg + "ServletChannelState", channel, req);
        }

        void handle(Runnable body, boolean async, boolean completionOnly, Runnable after) throws Exception {
            this.body = body;
            call(channel, "state", state, async, completionOnly, after);
            call(channel, "handle");
        }

        @Override
        public void dispatch(Runnable body) throws Exception {
            handle(body, false, false, null);
        }

        @Override
        public void startAsync() {
            try {
                call(state, "startAsync", (Object) null);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void redispatch(Runnable body) throws Exception {
            req.asyncStarted(false);
            handle(body, true, false, null);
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
            call(state, "asyncError", t);
        }

        @Override
        public void abortMarker(java.io.IOException e) throws Exception {
            Object out = f.instantiate(pkg + "HttpOutput", channel);
            call(out, "failWith", e);
            call(out, "write", new byte[1], 0, 1);
        }

        void terminalQuietly() {
            try {
                terminal(null);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Override
    protected Exchange exchange(AsyncRequest req) {
        return new Channel(req);
    }

    @Test
    public void requestAndResponseOfTheChannelGiveTheAttributes() throws Exception {
        for (int i = 0; i < 3; i++) { // the first request resolves the getters, the next ones reuse them
            f.clear();
            Exchange x = exchange(new AsyncRequest("PUT", "/items/" + i, 201 + i));
            x.dispatch(null);
            x.terminal(null);

            Map<String, Object> attrs = f.attrs(oneHttpSpan());
            assertEquals("PUT", attrs.get("http.request.method"));
            assertEquals("/items/" + i, attrs.get("url.path"));
            assertEquals(String.valueOf(201 + i), attrs.get("http.response.status_code"));
        }
    }

    @Test
    public void channelWithoutAResponseKeepsItsSpan() throws Exception {
        Channel x = new Channel(request("/noresponse"), null);
        x.dispatch(null);
        x.terminal(null);

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("GET", attrs.get("http.request.method"));
        assertEquals("/noresponse", attrs.get("url.path"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void completionOnlyHandleMakesNoSpan() throws Exception {
        final Channel x = (Channel) pending("/complete");
        onOtherThread(() -> x.handle(null, false, true, x::terminalQuietly));

        TraceRecord span = oneHttpSpan();
        assertEquals(describe(), 1, f.spans().size());
        assertEquals("complete", f.attrs(span).get("zorka.http.async.outcome"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void completionInsideTheFirstHandleIsASyncEnd() throws Exception {
        final Channel x = (Channel) exchange(request("/inside"));
        x.handle(x::startAsync, false, false, () -> {
            x.req.asyncStarted(false);
            x.terminalQuietly();
        });

        TraceRecord span = oneHttpSpan();
        assertEquals("200", f.attrs(span).get("http.response.status_code"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }
}
