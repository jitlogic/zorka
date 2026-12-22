package com.jitlogic.zorka.instrument.test.support;

import com.example.http.AsyncRequest;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.test.support.TestTaskScheduler;
import com.jitlogic.zorka.core.util.TaskScheduler;
import com.jitlogic.zorka.instrument.http.HttpModule;
import com.jitlogic.zorka.instrument.http.HttpStream;
import com.jitlogic.zorka.instrument.http.HttpTestAccess;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * The servlet async contract of a container begin point (SERVLET-SERVERS), through the real dispatch: fixture
 * classes under the container's names, instrumented by the agent. A subclass gives the container's Modules and
 * drives its begin point, redispatch, terminal hook and markers ({@link Exchange}).
 */
public abstract class ServletAsyncContract {

    protected static final String SERVLET = "com.example.http.TestServlet";

    private TaskScheduler savedScheduler;
    private TestTaskScheduler taskScheduler;
    protected HttpDispatchFixture f;

    /** One request on the container: its begin point, redispatch, terminal hook and markers. */
    protected abstract class Exchange {

        public final AsyncRequest req;

        protected Exchange(AsyncRequest req) {
            this.req = req;
        }

        /** The first dispatch through the container's begin point; {@code body} runs inside the servlet. */
        public abstract void dispatch(Runnable body) throws Exception;

        /** An async dispatch of the open request ({@code AsyncContext.dispatch}). */
        public abstract void redispatch(Runnable body) throws Exception;

        /** The container's terminal hook of the request ({@code error}: the one the hook carries, if any). */
        public abstract void terminal(Throwable error) throws Exception;

        /** The container's timeout marker. */
        public abstract void timeoutMarker() throws Exception;

        /** The container's error marker. */
        public abstract void errorMarker(Throwable t) throws Exception;

        /** A failed response write (a client that went away): the container's abort marker. */
        public void abortMarker(IOException e) throws Exception {
            errorMarker(e);
        }

        /** The application starts async processing (inside the first dispatch). */
        public void startAsync() {
            req.asyncStarted(true);
        }

        /** "Async started" answers true for the next {@code reads} reads only (a completion racing the return). */
        public void startedFor(int reads) {
            req.asyncStartedFor(reads);
        }

        /** The container recycles the request object for a new request (its terminal event was lost). */
        public void recycle() {
            req.asyncStarted(false).dispatcherType("REQUEST");
        }
    }

    /** @return Module ids of the container */
    protected abstract String[] modules();

    /** @return a new exchange of the container for the request */
    protected abstract Exchange exchange(AsyncRequest req);

    /** @return true for containers that reuse request objects (the stale-request rule applies) */
    protected boolean recycling() {
        return false;
    }

    /**
     * @return true for containers that can run the next dispatch or the completion of a request on another thread
     * before its first dispatch returns (Undertow, Jetty 12): the request is registered when async starts
     */
    protected boolean registersAtStartAsync() {
        return false;
    }

    @Before
    public void startFixture() {
        savedScheduler = TaskScheduler.instance();
        taskScheduler = TestTaskScheduler.instance();
        f = HttpDispatchFixture.start(modules());
    }

    @After
    public void stopFixture() throws Exception {
        if (f != null) {
            f.close();
        }
        Field instance = TaskScheduler.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, savedScheduler);
    }

    // helpers for subclasses

    protected Object servlet(Runnable body) {
        return f.instantiate(SERVLET, body);
    }

    protected static Object call(Object target, String method, Object... args) throws Exception {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(method) && m.getParameterTypes().length == args.length) {
                    m.setAccessible(true);
                    try {
                        return m.invoke(target, args);
                    } catch (InvocationTargetException e) {
                        if (e.getCause() instanceof Exception) {
                            throw (Exception) e.getCause();
                        }
                        throw e;
                    }
                }
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + method);
    }

    protected static void onOtherThread(final ThrowingRunnable r) throws Exception {
        final Exception[] failure = new Exception[1];
        Thread t = new Thread(() -> {
            try {
                r.run();
            } catch (Exception e) {
                failure[0] = e;
            }
        });
        t.start();
        t.join(10000);
        if (failure[0] != null) {
            throw failure[0];
        }
    }

    protected interface ThrowingRunnable {
        void run() throws Exception;
    }

    protected long calls(String labels) {
        return ((Number) f.zabbix("http.server.calls[" + labels + "]")).longValue();
    }

    protected double active() {
        taskScheduler.runCycle("*");
        return ((Number) f.zabbix("http.server.active_requests.value")).doubleValue();
    }

    protected List<TraceRecord> spans(String type) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord r : f.spans()) {
            if (type.equals(f.type(r))) {
                ret.add(r);
            }
        }
        return ret;
    }

    protected TraceRecord oneHttpSpan() {
        List<TraceRecord> http = spans("http");
        assertEquals(describe(), 1, http.size());
        return http.get(0);
    }

    protected boolean callTreeHas(TraceRecord r, String method) {
        if (method.equals(f.fixture().symbols().symbolName(r.getMethodId()))) {
            return true;
        }
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                if (callTreeHas(c, method)) {
                    return true;
                }
            }
        }
        return false;
    }

    protected String tree(TraceRecord r) {
        StringBuilder sb = new StringBuilder(f.fixture().symbols().symbolName(r.getClassId())).append('.')
            .append(f.fixture().symbols().symbolName(r.getMethodId())).append('(');
        if (r.getChildren() != null) {
            for (TraceRecord c : r.getChildren()) {
                sb.append(tree(c)).append(' ');
            }
        }
        return sb.append(')').toString();
    }

    protected String describe() {
        StringBuilder sb = new StringBuilder("[");
        for (TraceRecord r : f.spans()) {
            sb.append(f.type(r)).append(' ').append(f.attrs(r)).append("; ");
        }
        return sb.append(']').toString();
    }

    /** A servlet body long enough to stay in the Call Tree (over the tracer's minimum method time). */
    protected static void work() {
        try {
            Thread.sleep(2);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    protected AsyncRequest request(String uri) {
        return new AsyncRequest("GET", uri, 200);
    }

    /** A first dispatch that starts async processing and returns; the request stays pending. */
    protected Exchange pending(String uri) throws Exception {
        final Exchange x = exchange(request(uri));
        x.dispatch(() -> {
            x.startAsync();
            work();
        });
        assertEquals("no terminal event at the first dispatch's return", 0L, calls(""));
        assertTrue(describe(), f.spans().isEmpty());
        return x;
    }

    // the contract

    @Test
    public void syncRequestHasOneSpanAndOneTerminalEvent() throws Exception {
        Exchange x = exchange(request("/sync"));
        x.dispatch(null);
        x.terminal(null);

        TraceRecord span = oneHttpSpan();
        assertEquals("200", f.attrs(span).get("http.response.status_code"));
        assertNull(f.attrs(span).get("zorka.http.async.outcome"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void asyncRequestEndsOnceFromAnotherThreadWithTheFirstDispatchsSpan() throws Exception {
        final Exchange x = pending("/async");
        assertEquals(1.0, active(), 0.0);
        Thread.sleep(50);
        onOtherThread(() -> x.terminal(null));
        onOtherThread(() -> x.terminal(null));

        TraceRecord span = oneHttpSpan();
        Map<String, Object> attrs = f.attrs(span);
        assertEquals(describe(), 1, f.spans().size());
        assertEquals("complete", attrs.get("zorka.http.async.outcome"));
        assertEquals("200", attrs.get("http.response.status_code"));
        assertEquals("SERVER", attrs.get("span.kind"));
        assertTrue("duration from the first dispatch: " + span.getDuration(), span.getDuration() >= 50000000L);
        assertTrue("the first dispatch's Call Tree", callTreeHas(span, "service"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void terminalRacingTheRegistrationEndsTheRequestWithItsDispatch() throws Exception {
        Assume.assumeFalse("registered at startAsync: serverReturn does not re-check started",
            registersAtStartAsync());
        final Exchange x = exchange(request("/race"));
        x.dispatch(() -> {
            x.startAsync();
            work();
            x.startedFor(1);
        });
        x.terminal(null);

        TraceRecord span = oneHttpSpan();
        assertEquals("200", f.attrs(span).get("http.response.status_code"));
        assertTrue("the dispatch's Call Tree", callTreeHas(span, "service"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
        assertNull("no Async Span left under the key", f.fixture().agent().getTracerLib().asyncSpanGet(x.req,
            "http.response.status_code"));
    }

    @Test
    public void timeoutMarkerGivesOutcomeTimeout() throws Exception {
        final Exchange x = pending("/timeout");
        x.req.getResponse().setStatus(500);
        onOtherThread(() -> {
            x.timeoutMarker();
            x.terminal(null);
        });

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("timeout", attrs.get("zorka.http.async.outcome"));
        assertEquals("500", attrs.get("http.response.status_code"));
        assertEquals("timeout", attrs.get("error.type"));
        assertEquals(1L, calls("GET,(unmatched),500"));
    }

    @Test
    public void errorMarkerGivesOutcomeError() throws Exception {
        final Exchange x = pending("/error");
        x.req.getResponse().setStatus(500);
        onOtherThread(() -> {
            x.errorMarker(new IllegalStateException("boom"));
            x.terminal(null);
        });

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("error", attrs.get("zorka.http.async.outcome"));
        assertEquals(IllegalStateException.class.getName(), attrs.get("error.type"));
        assertEquals("boom", attrs.get("exception.message"));
    }

    @Test
    public void ioErrorGivesOutcomeAbort() throws Exception {
        final Exchange x = pending("/stream");
        onOtherThread(() -> {
            x.errorMarker(new IOException("broken pipe"));
            x.terminal(null);
        });

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("abort", attrs.get("zorka.http.async.outcome"));
        assertEquals(IOException.class.getName(), attrs.get("error.type"));
    }

    @Test
    public void failedResponseWriteGivesOutcomeAbort() throws Exception {
        final Exchange x = pending("/stream");
        onOtherThread(() -> {
            try {
                x.abortMarker(new java.io.EOFException("reset"));
            } catch (IOException e) {
                // the writer sees it and completes
            }
            x.terminal(null);
        });

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("abort", attrs.get("zorka.http.async.outcome"));
        assertEquals(java.io.EOFException.class.getName(), attrs.get("error.type"));
    }

    @Test
    public void redispatchMakesOneAsyncChildSpanAndNoSecondServerSpan() throws Exception {
        final Exchange x = pending("/deferred");
        onOtherThread(() -> x.redispatch(ServletAsyncContract::work));
        assertEquals("the redispatch ends nothing", 0L, calls(""));
        onOtherThread(() -> x.terminal(null));

        TraceRecord server = oneHttpSpan();
        List<TraceRecord> async = spans("async");
        assertEquals(describe(), 1, async.size());
        assertEquals(describe(), 2, f.spans().size());
        assertTrue("the redispatch's Call Tree: " + tree(async.get(0)), callTreeHas(async.get(0), "service"));
        assertEquals(server.getMarker().getDstate().getTraceIdHex(),
            async.get(0).getMarker().getDstate().getTraceIdHex());
        assertEquals("complete", f.attrs(server).get("zorka.http.async.outcome"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void redispatchOnAnotherThreadBeforeTheFirstDispatchReturnsBeginsNoSecondServerSpan() throws Exception {
        Assume.assumeTrue(registersAtStartAsync());
        final Exchange x = exchange(request("/early"));
        x.dispatch(() -> {
            x.startAsync();
            work();
            inside(() -> onOtherThread(() -> x.redispatch(ServletAsyncContract::work)));
        });
        assertEquals("the redispatch ends nothing", 0L, calls(""));
        assertEquals(1.0, active(), 0.0);
        onOtherThread(() -> x.terminal(null));

        TraceRecord server = oneHttpSpan();
        assertEquals("complete", f.attrs(server).get("zorka.http.async.outcome"));
        assertTrue("the first dispatch's Call Tree", callTreeHas(server, "service"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void completionOnAnotherThreadBeforeTheFirstDispatchReturnsEndsTheRequestOnce() throws Exception {
        Assume.assumeTrue(registersAtStartAsync());
        final Exchange x = exchange(request("/early-complete"));
        x.dispatch(() -> {
            x.startAsync();
            work();
            inside(() -> onOtherThread(() -> x.terminal(null)));
        });
        assertEquals("ended by the terminal event, before the dispatch's return", 1L, calls(""));
        onOtherThread(() -> x.terminal(null));

        TraceRecord server = oneHttpSpan();
        assertEquals(describe(), 1, f.spans().size());
        assertEquals("complete", f.attrs(server).get("zorka.http.async.outcome"));
        assertEquals("200", f.attrs(server).get("http.response.status_code"));
        assertTrue("the first dispatch's Call Tree", callTreeHas(server, "service"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
        assertNull("no Async Span left under the key", f.fixture().agent().getTracerLib().asyncSpanGet(x.req,
            "http.response.status_code"));
    }

    /** Runs {@code r} inside a servlet body (which cannot throw checked exceptions). */
    private static void inside(ThrowingRunnable r) {
        try {
            r.run();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    public void firstDispatchOnAStillOpenKeyEndsTheStaleRequest() throws Exception {
        Assume.assumeTrue(recycling());
        Exchange x = pending("/lost");
        x.recycle();
        x.dispatch(null);

        assertEquals(1L, calls("GET,(unmatched),200"));
        assertEquals("the stale one, ended first", 2L, calls(""));
        List<TraceRecord> http = spans("http");
        assertEquals(describe(), 2, http.size());
        Map<String, Object> stale = f.attrs(http.get(0));
        assertEquals("_OTHER", stale.get("error.type"));
        assertEquals("error", stale.get("zorka.http.async.outcome"));
        assertNull(f.attrs(http.get(1)).get("error.type"));
        assertEquals(0.0, active(), 0.0);
    }

    // streams ended by a failed send (STREAMING, Decision 13): the request lingers under its async key

    private HttpModule http() {
        return f.fixture().module(HttpModule.class);
    }

    /** A pending request with a stream state, ended by a failed send from another thread; @return its exchange */
    private Exchange failedStream(String uri, final Object emitter) throws Exception {
        final Exchange x = exchange(request(uri));
        final HttpStream[] s = new HttpStream[1];
        x.dispatch(() -> {
            x.startAsync();
            s[0] = http().serverStream(emitter);
            work();
        });
        assertNotNull(s[0]);
        onOtherThread(() -> assertTrue(http().streamFailed(s[0], new IOException("Broken pipe"))));
        return x;
    }

    @Test
    public void redispatchAfterAFailedSendBeginsNothing() throws Exception {
        final Object emitter = new Object();
        final Exchange x = failedStream("/stream", emitter);
        final boolean[] bound = {true};
        onOtherThread(() -> {
            x.redispatch(ServletAsyncContract::work);
            bound[0] = HttpTestAccess.threadBound(http());
        });
        onOtherThread(() -> x.terminal(null));

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals(describe(), 1, f.spans().size());
        assertEquals("abort", attrs.get("zorka.http.async.outcome"));
        assertEquals("disconnect", attrs.get("http.response.stream.close"));
        assertEquals(IOException.class.getName(), attrs.get("error.type"));
        assertFalse("the redispatch thread is not bound afterwards", bound[0]);
        assertEquals("no request-duration sample", 0L, calls(""));
        assertEquals(1L, ((Number) f.zabbix("http.server.stream.calls[]")).longValue());
        assertEquals(0.0, active(), 0.0);
        assertEquals("nothing left after the terminal hook", 0, HttpTestAccess.registrySize(http()));
    }

    @Test
    public void lingeringRequestWithoutTerminalHookExpires() throws Exception {
        f.close();
        f = HttpDispatchFixture.start(modules(), "tracer.async.timeout", "300");
        final Object emitter = new Object();
        final Exchange x = failedStream("/stream", emitter);
        onOtherThread(() -> x.redispatch(ServletAsyncContract::work));
        assertEquals(0.0, active(), 0.0);
        assertEquals("lingers under its async key", 1, HttpTestAccess.registrySize(http()));
        Thread.sleep(400);

        assertEquals("never -1", 0.0, active(), 0.0);
        assertEquals("dropped at tracer.async.timeout", 0, HttpTestAccess.registrySize(http()));
        assertEquals(describe(), 1, spans("http").size());
        assertEquals(1L, ((Number) f.zabbix("http.server.stream.calls[]")).longValue());
        assertEquals(0L, calls(""));
        assertNotNull(x);
    }

    @Test
    public void newRequestOnTheKeyOfALingeringOneBeginsNormally() throws Exception {
        Assume.assumeTrue(recycling());
        final Object emitter = new Object();
        final Exchange x = failedStream("/stream", emitter);
        x.recycle();
        x.dispatch(() -> {
            x.startAsync();
            work();
        });
        assertEquals("the new request is open", 1.0, active(), 0.0);
        onOtherThread(() -> x.terminal(null));

        List<TraceRecord> http = spans("http");
        assertEquals(describe(), 2, http.size());
        assertEquals("disconnect", f.attrs(http.get(0)).get("http.response.stream.close"));
        assertEquals("complete", f.attrs(http.get(1)).get("zorka.http.async.outcome"));
        assertEquals(1L, calls(""));
        assertEquals(1L, ((Number) f.zabbix("http.server.stream.calls[]")).longValue());
        assertEquals(0.0, active(), 0.0);
        assertEquals(0, HttpTestAccess.registrySize(http()));
    }

    // Decision 14: every stream request that was pending async lingers after its terminal event, whichever came first

    private void restartWithTimeout(String millis) {
        f.close();
        f = HttpDispatchFixture.start(modules(), "tracer.async.timeout", millis);
    }

    /** A pending request with a stream state ({@code events} events counted); @return the state */
    private HttpStream pendingStream(final Exchange x, final Object emitter, final int events) throws Exception {
        final HttpStream[] s = new HttpStream[1];
        x.dispatch(() -> {
            x.startAsync();
            s[0] = http().serverStream(emitter);
            for (int i = 0; i < events; i++) {
                s[0].event(3);
            }
            work();
        });
        assertNotNull(s[0]);
        return s[0];
    }

    @Test
    public void containerEndedStreamLingersAndItsRedispatchBeginsNothing() throws Exception {
        restartWithTimeout("1000");
        final Object emitter = new Object();
        final Exchange x = exchange(request("/stream"));
        final HttpStream s = pendingStream(x, emitter, 2);
        onOtherThread(() -> {
            try {
                x.abortMarker(new IOException("Broken pipe"));
            } catch (IOException e) {
                // the writer sees it
            }
            x.terminal(null);
        });
        final boolean[] failed = {true};
        onOtherThread(() -> failed[0] = http().streamFailed(s, new IOException("Broken pipe")));
        final boolean[] bound = {true};
        onOtherThread(() -> {
            x.redispatch(ServletAsyncContract::work);
            bound[0] = HttpTestAccess.threadBound(http());
        });

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals(describe(), 1, f.spans().size());
        assertEquals("abort", attrs.get("zorka.http.async.outcome"));
        assertEquals("disconnect", attrs.get("http.response.stream.close"));
        assertFalse("the container ended it first", failed[0]);
        assertFalse("the redispatch thread is not bound afterwards", bound[0]);
        assertEquals("no request-duration sample", 0L, calls(""));
        assertEquals(1L, ((Number) f.zabbix("http.server.stream.calls[]")).longValue());
        assertEquals(0.0, active(), 0.0);
        assertEquals("only the lingering key", 1, HttpTestAccess.registrySize(http()));
        Thread.sleep(1200);
        assertEquals(0.0, active(), 0.0);
        assertEquals("dropped at tracer.async.timeout", 0, HttpTestAccess.registrySize(http()));
    }

    @Test
    public void streamCompletedByTheContainerLingersUntilExpiry() throws Exception {
        restartWithTimeout("1000");
        final Object emitter = new Object();
        final Exchange x = exchange(request("/stream"));
        pendingStream(x, emitter, 5);
        onOtherThread(() -> x.terminal(null));

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("complete", attrs.get("http.response.stream.close"));
        assertEquals(5L, attrs.get("http.response.stream.events"));
        assertEquals(1, HttpTestAccess.registrySize(http()));
        Thread.sleep(1200);
        assertEquals(0.0, active(), 0.0);
        assertEquals(0, HttpTestAccess.registrySize(http()));
    }

    /** Real clock: the sleep waits past the limit, so a loaded host only makes it longer. */
    @Test
    public void openStreamOutlivesTheAsyncTimeout() throws Exception {
        restartWithTimeout("1000");
        final Object emitter = new Object();
        final Exchange x = exchange(request("/stream"));
        pendingStream(x, emitter, 2);
        Thread.sleep(1200);

        assertEquals("still in progress", 1.0, active(), 0.0);
        http().stream(emitter).event(3);
        onOtherThread(() -> x.terminal(null));

        Map<String, Object> attrs = f.attrs(oneHttpSpan());
        assertEquals("complete", attrs.get("http.response.stream.close"));
        assertEquals(3L, attrs.get("http.response.stream.events"));
        assertEquals(1L, ((Number) f.zabbix("http.server.stream.calls[]")).longValue());
        assertEquals(0.0, active(), 0.0);
        assertEquals("lingers for another tracer.async.timeout from its end", 1,
            HttpTestAccess.registrySize(http()));
        onOtherThread(() -> x.redispatch(ServletAsyncContract::work));
        assertEquals(describe(), 1, f.spans().size());
        assertEquals(0L, calls(""));
    }

    @Test
    public void asyncRequestWithoutAStreamLeavesNothingAfterItsEnd() throws Exception {
        final Exchange x = pending("/async");
        onOtherThread(() -> x.terminal(null));

        oneHttpSpan();
        assertEquals(0, HttpTestAccess.registrySize(http()));
        assertEquals(0.0, active(), 0.0);
    }

    @Test
    public void newRequestOnTheKeyOfAContainerEndedStreamBeginsNormally() throws Exception {
        Assume.assumeTrue(recycling());
        final Object emitter = new Object();
        final Exchange x = exchange(request("/stream"));
        pendingStream(x, emitter, 1);
        onOtherThread(() -> x.terminal(null));
        x.recycle();
        x.dispatch(() -> {
            x.startAsync();
            work();
        });
        assertEquals("the new request is open", 1.0, active(), 0.0);
        onOtherThread(() -> x.terminal(null));

        List<TraceRecord> http = spans("http");
        assertEquals(describe(), 2, http.size());
        assertEquals("complete", f.attrs(http.get(0)).get("http.response.stream.close"));
        assertNull(f.attrs(http.get(1)).get("http.response.stream.close"));
        assertEquals("complete", f.attrs(http.get(1)).get("zorka.http.async.outcome"));
        assertEquals(1L, calls(""));
        assertEquals(0.0, active(), 0.0);
        assertEquals(0, HttpTestAccess.registrySize(http()));
    }
}
