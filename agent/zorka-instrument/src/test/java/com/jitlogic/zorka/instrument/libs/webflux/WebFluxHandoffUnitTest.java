package com.jitlogic.zorka.instrument.libs.webflux;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * Hand-off of {@code libs/webflux}: the request's inbound work on the event loop and its tasks on Reactor scheduler
 * threads run in child Spans of the server Async Span, with Call Trees, in its trace (criterion 2, hand-off part).
 */
public class WebFluxHandoffUnitTest extends WebFluxTestBase {

    @Test
    public void eventLoopAndSchedulerHopsAreChildSpansWithCallTreesInTheServerTrace() {
        start();
        Map<String, Object> r = serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "hop",
            "headers", Collections.singletonMap("traceparent", "00-" + T + "-" + S + "-01"));

        assertEquals("hopped", r.get("body"));
        assertEquals("parallel-schedule", r.get("thread.schedule"));
        assertEquals("parallel-fromExecutor", r.get("thread.fromExecutor"));
        assertEquals("parallel-virtual", r.get("thread.virtual"));
        TraceRecord server = onlyServerSpan();
        List<TraceRecord> children = childrenOf(server);
        TraceRecord loop = null;
        for (TraceRecord c : children) {
            if (callTreeHas(c, "item")) {
                loop = c;
            }
        }
        assertNotNull("event-loop child with the controller: " + describe(out), loop);
        assertEquals("async", name(loop.getMarker().getTraceId()));
        assertEquals(T, ctx(loop).getTraceIdHex());

        int hops = 0;
        for (TraceRecord c : childrenOf(loop)) {
            if (callTreeHas(c, "onScheduler")) {
                assertEquals(T, ctx(c).getTraceIdHex());
                assertEquals("async", name(c.getMarker().getTraceId()));
                hops++;
            }
        }
        assertEquals("one child per hop: " + describe(out), 3, hops);
    }

    @Test
    public void aTaskMadeOutsideAnySpanIsNotBound() throws Exception {
        start();
        Runnable task = (Runnable) call("task", (Runnable) () -> { });
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            Future<?> done = exec.submit(task);
            done.get(10, TimeUnit.SECONDS);
        } finally {
            exec.shutdownNow();
        }
        assertTrue(describe(out), out.isEmpty());
    }

    @Test
    public void withoutTheModuleNothingIsResumed() {
        startWith(new String[]{"http"});
        serve("uri", "/webflux/items/1", "route", "/webflux/items/{id}", "action", "hop");

        assertTrue(describe(out), out.isEmpty());
    }
}
