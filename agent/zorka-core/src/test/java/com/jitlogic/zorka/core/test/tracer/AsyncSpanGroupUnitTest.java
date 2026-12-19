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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** Async Spans and the trace group: submitted or dropped together with the Span they began in; expiry. */
public class AsyncSpanGroupUnitTest extends AsyncSpanTestBase {

    private long dropped() {
        return count(AgentDiagnostics.TRACES_DROPPED);
    }

    @Test
    public void a_asyncSpanEndingAfterADroppedParentIsDropped() throws Exception {
        TraceMarker.setMinTraceTime(1000 * MS);
        Object key = new Object();
        long before = dropped();

        invoke(fx, "inSpan", key, null); // the Span is short: dropped
        onThread("end", key, null);

        assertEquals(0, out.size());
        assertEquals(before + 2, dropped());
    }

    @Test
    public void b_shortAsyncSpanEndingInsideTheParentIsSubmittedAfterTheParent() throws Exception {
        TraceMarker.setMinTraceTime(1000 * MS);
        final Object key = new Object();

        invoke(fx, "inSpanKept", null, (Runnable) () -> {
            tracer.asyncSpanBegin("inner", key);
            tracer.asyncSpanEnd(key, null);
        });

        assertEquals(2, out.size());
        assertEquals("P", name(out.get(0).getTraceId()));
        assertEquals("inner", name(out.get(1).getTraceId()));
    }

    @Test
    public void b_asyncSpanThatEndedBeforeTheParentWaitsForItsDecision() throws Exception {
        TraceMarker.setMinTraceTime(1000 * MS);
        final Object key = new Object();
        final int[] seenInBody = new int[1];

        invoke(fx, "inSpanKept", null, (Runnable) () -> {
            tracer.asyncSpanBegin("inner", key);
            tracer.asyncSpanEnd(key, null);
            seenInBody[0] = out.size();
        });

        assertEquals("nothing is emitted before the parent decides", 0, seenInBody[0]);
        assertEquals(2, out.size());
    }

    @Test
    public void c_longAsyncSpanKeepsAShortParentWhoseOwnRuleSaysDrop() throws Exception {
        TraceMarker.setMinTraceTime(20 * MS);
        final Object key = new Object();

        invoke(fx, "inSpanLong", null, (Runnable) () -> {
            tracer.asyncSpanBegin("long", key);
            Thread b = new Thread(() -> {
                try {
                    Thread.sleep(30);
                } catch (InterruptedException e) {
                    return;
                }
                tracer.asyncSpanEnd(key, null);
            });
            b.start();
            try {
                b.join(10000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertEquals(2, out.size());
        assertEquals("long", name(out.get(0).getTraceId()));
        assertEquals("P", name(out.get(1).getTraceId()));
        assertTrue(out.get(0).getDuration() >= 20 * MS);
        assertTrue("the parent is shorter than its own minimum", out.get(1).getDuration() < 10000 * MS);
    }

    @Test
    public void d_257ShortAsyncSpansPendingOnOneOpenParentKeep256() throws Exception {
        TraceMarker.setMinTraceTime(1000 * MS);
        long overflow = count(AgentDiagnostics.ASYNC_OVERFLOW);

        invoke(fx, "inSpanKept", null, (Runnable) () -> {
            for (int i = 0; i < 257; i++) {
                Object key = new Object();
                tracer.asyncSpanBegin("m", key);
                tracer.asyncSpanEnd(key, null);
            }
        });

        assertEquals(1 + 256, out.size());
        assertEquals("P", name(out.get(0).getTraceId()));
        assertEquals(overflow + 1, count(AgentDiagnostics.ASYNC_OVERFLOW));
    }

    @Test
    public void rootAsyncSpanShorterThanTheMinimumIsDroppedAndOneWithAnErrorIsKept() throws Exception {
        TraceMarker.setMinTraceTime(1000 * MS);
        Object ok = new Object(), failed = new Object();
        long before = dropped();

        tracer.asyncSpanBegin("r", ok);
        tracer.asyncSpanBegin("r", failed);
        tracer.asyncSpanEnd(ok, null);
        tracer.asyncSpanEnd(failed, new RuntimeException("x"));

        assertEquals(1, out.size());
        assertTrue(out.get(0).getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertEquals(before + 1, dropped());
    }

    @Test
    public void expiredAsyncSpanIsRemovedByTheNextBeginAndNeverEmitted() throws Exception {
        final AtomicLong clock = new AtomicLong(5000 * MS);
        LTracer lt = (LTracer) agentInstance.getTracer();
        lt.setAsyncTable(new AsyncTable(100, 1000 * MS, new LongSupplier() {
            @Override
            public long getAsLong() {
                return clock.get();
            }
        }));
        TraceMarker.setMinTraceTime(0);
        Object k1 = new Object(), k2 = new Object();
        long expired = count(AgentDiagnostics.ASYNC_EXPIRED), ended = count(AgentDiagnostics.ASYNC_ENDED);

        tracer.asyncSpanBegin("t", k1);
        clock.addAndGet(1001 * MS);
        tracer.asyncSpanBegin("t", k2); // sweeps

        assertEquals(expired + 1, count(AgentDiagnostics.ASYNC_EXPIRED));
        assertEquals(1, lt.getAsyncTable().size());

        tracer.asyncSpanEnd(k1, null);

        assertEquals(0, out.size());
        assertEquals(ended, count(AgentDiagnostics.ASYNC_ENDED));
    }

    @Test
    public void timesComeFromTheTablesClock() throws Exception {
        final AtomicLong clock = new AtomicLong(5000 * MS);
        LTracer lt = (LTracer) agentInstance.getTracer();
        lt.setAsyncTable(new AsyncTable(100, 100000 * MS, new LongSupplier() {
            @Override
            public long getAsLong() {
                return clock.get();
            }
        }));
        Object key = new Object();

        tracer.asyncSpanBegin("t", key);
        clock.addAndGet(60 * MS);
        tracer.asyncSpanEnd(key, null);

        assertEquals(1, out.size());
        TraceRecord rec = out.get(0);
        assertEquals(5000 * MS, rec.getTstart());
        assertEquals(5060 * MS, rec.getTstop());
    }
}
