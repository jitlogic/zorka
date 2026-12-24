/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.tracer;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

import static com.jitlogic.zorka.common.stats.AgentDiagnostics.ASYNC_BEGUN;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/**
 * {@code asyncBeginIn}: the parent of the Async Span comes from the context bound to a second object, not from the
 * Span of the calling thread. The "requests" are the Spans "P" of the hand-off fixture.
 */
public class AsyncSpanBeginInUnitTest extends HandOffTestBase {

    private final Object key = new Object();

    /** Request one: hands its context off to {@code context} and ends. */
    private TraceRecord request(Runnable context) throws Exception {
        invoke(fx, "viaExecutorKept", DISCARD, context);
        return records().get(records().size() - 1);
    }

    /** Runs the work inside the Span of another request, on its thread. */
    private TraceRecord insideAnotherRequest(final Runnable work) throws Exception {
        invoke(fx, "viaExecutorKept", (Executor) task -> work.run(), newTask());
        List<TraceRecord> requests = ofType(records(), "P");
        return requests.get(requests.size() - 1);
    }

    private TraceRecord endedSpan() {
        assertTrue(tracer.asyncSpanEnd(key, null) >= 0);
        List<TraceRecord> spans = ofType(records(), "db");
        assertEquals(1, spans.size());
        return spans.get(0);
    }

    private static DTraceContext ctx(TraceRecord r) {
        return r.getMarker().getDstate();
    }

    private static void assertChildOf(TraceRecord parent, TraceRecord child) {
        assertEquals(ctx(parent).getTraceId1(), ctx(child).getTraceId1());
        assertEquals(ctx(parent).getTraceId2(), ctx(child).getTraceId2());
        assertEquals(ctx(parent).getSpanId(), ctx(child).getParentId());
        assertNotEquals(ctx(parent).getSpanId(), ctx(child).getSpanId());
    }

    @Test
    public void aBoundContextKeyIsTheParentAlsoInsideAnotherTrace() throws Exception {
        Runnable context = newTask();
        TraceRecord first = request(context);

        TraceRecord second = insideAnotherRequest(() -> tracer.asyncSpanBeginIn("db", key, context));

        TraceRecord span = endedSpan();
        assertChildOf(first, span);
        assertNotEquals(ctx(second).getSpanId(), ctx(span).getParentId());
        assertSame(first.getMarker().getGroup(), span.getMarker().getGroup());
    }

    @Test
    public void theProcessorReadsBothKeysAndTheTraceTypeFromTheRecord() throws Exception {
        Runnable context = newTask();
        TraceRecord first = request(context);
        Map<String, Object> rec = new HashMap<>();
        rec.put("KEY", key);
        rec.put("IN", context);
        rec.put("TYPE", "db");

        insideAnotherRequest(() -> assertSame(rec, tracer.asyncBeginIn("${TYPE}", "KEY", "IN").process(rec)));

        assertChildOf(first, endedSpan());
    }

    @Test
    public void anUnboundOrNullContextKeyIsAPlainBegin() throws Exception {
        for (Object context : new Object[]{new Object(), null}) {
            out.clear();
            TraceRecord request = insideAnotherRequest(() -> tracer.asyncSpanBeginIn("db", key, context));
            assertChildOf(request, endedSpan());

            out.clear();
            tracer.asyncSpanBeginIn("db", key, context);
            TraceRecord root = endedSpan();
            assertEquals("no Span on the thread: a Root Span", 0, ctx(root).getParentId());
        }
    }

    @Test
    public void anExpiredHandOffIsAPlainBegin() throws Exception {
        AtomicLong clock = new AtomicLong(1000 * MS);
        ((LTracer) agentInstance.getTracer()).setAsyncTable(new AsyncTable(10, 1000 * MS, clock::get));
        Runnable context = newTask();
        request(context);
        clock.addAndGet(1001 * MS);

        TraceRecord second = insideAnotherRequest(() -> tracer.asyncSpanBeginIn("db", key, context));

        assertChildOf(second, endedSpan());
    }

    @Test
    public void anOpenAsyncSpanIsAContextToo() throws Exception {
        Object outer = new Object();
        TraceRecord first = insideAnotherRequest(() -> tracer.asyncSpanBegin("outer", outer));

        insideAnotherRequest(() -> tracer.asyncSpanBeginIn("db", key, outer));
        TraceRecord span = endedSpan();
        tracer.asyncSpanEnd(outer, null);

        TraceRecord outerSpan = ofType(records(), "outer").get(0);
        assertChildOf(outerSpan, span);
        assertChildOf(first, outerSpan);
    }

    @Test
    public void theBindingStaysForMoreSpans() throws Exception {
        Runnable context = newTask();
        TraceRecord first = request(context);
        Object key2 = new Object();

        tracer.asyncSpanBeginIn("db", key, context);
        tracer.asyncSpanBeginIn("db", key2, context);
        tracer.asyncSpanEnd(key, null);
        tracer.asyncSpanEnd(key2, null);

        List<TraceRecord> spans = ofType(records(), "db");
        assertEquals(2, spans.size());
        assertChildOf(first, spans.get(0));
        assertChildOf(first, spans.get(1));
    }

    @Test
    public void theFirstBeginOfAKeyWins() throws Exception {
        Runnable context = newTask();
        TraceRecord first = request(context);
        long begun = count(ASYNC_BEGUN);

        tracer.asyncSpanBeginIn("db", key, context);
        insideAnotherRequest(() -> tracer.asyncSpanBeginIn("db", key, null));

        assertEquals(begun + 1, count(ASYNC_BEGUN));
        assertChildOf(first, endedSpan());
    }

    /** Minimum trace time 50 ms: the first request is short and dropped, the second one is kept. */
    @Test
    public void theSpanIsDroppedWithTheTraceItsContextBelongsTo() throws Exception {
        TraceMarker.setMinTraceTime(50 * MS); // the base restores the saved value
        Runnable context = newTask();
        invoke(fx, "viaExecutor", DISCARD, context);

        insideAnotherRequest(() -> tracer.asyncSpanBeginIn("db", key, context));
        assertTrue(tracer.asyncSpanEnd(key, null) >= 0);

        assertEquals(1, ofType(records(), "P").size());
        assertEquals(0, ofType(records(), "db").size());
    }
}
