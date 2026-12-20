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
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** {@code asyncRekey}: moving an open Async Span (or hand-off) to a new key. */
public class AsyncSpanRekeyUnitTest extends AsyncSpanTestBase {

    private LTracer lt() {
        return (LTracer) agentInstance.getTracer();
    }

    private Map<String, Object> rec(Object oldKey, Object newKey) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("OLD", oldKey);
        rec.put("NEW", newKey);
        return rec;
    }

    @Test
    public void spanRekeyedFromAToBEndsThroughBWithItsStartAttributesAndContext() throws Exception {
        Object a = new Object(), b = new Object();
        long t0 = System.nanoTime();
        invoke(fx, "inSpanKept", a, null);
        tracer.asyncSpanAttr(a, "myattr", "before");
        DTraceContext ctx = out.get(0).getMarker().getDstate();
        Thread.sleep(5);

        tracer.asyncRekey("OLD", "NEW").process(rec(a, b));
        Thread.sleep(5);
        long d = tracer.asyncSpanEnd(b, null);
        long elapsed = System.nanoTime() - t0;

        assertEquals(2, out.size());
        TraceRecord span = out.get(1);
        assertEquals(d, span.getDuration());
        assertTrue("from the first begin: " + d, d >= 10 * MS && d <= elapsed + MS);
        assertEquals("before", span.getAttr(sid("myattr")));
        assertEquals(ctx.getSpanId(), span.getMarker().getDstate().getParentId());
        assertEquals(ctx.getTraceId1(), span.getMarker().getDstate().getTraceId1());
    }

    @Test
    public void endingThroughTheOldKeyAfterARekeyDoesNothing() {
        Object a = new Object(), b = new Object();
        tracer.asyncSpanBegin("t", a);

        tracer.asyncSpanRekey(a, b);

        assertEquals(-1L, tracer.asyncSpanEnd(a, null));
        assertEquals(0, out.size());
        assertNotNull(tracer.asyncSpanGet(b, "component"));
        assertEquals(1, lt().getAsyncTable().size());
    }

    @Test
    public void rekeyToAKeyWithASpanFromAKeyWithoutOneOrWithANullKeyChangesNothing() {
        Object a = new Object(), b = new Object(), free = new Object();
        tracer.asyncSpanBegin("ta", a);
        tracer.asyncSpanBegin("tb", b);

        tracer.asyncSpanRekey(a, b);
        tracer.asyncRekey("OLD", "NEW").process(rec(free, new Object()));
        tracer.asyncSpanRekey(null, new Object());
        tracer.asyncSpanRekey(a, null);
        tracer.asyncRekey("OLD", "NEW").process(rec(a, null));
        tracer.asyncRekey("OLD", "NEW").process(rec(null, new Object()));

        assertEquals("ta", tracer.asyncSpanGet(a, "component"));
        assertEquals("tb", tracer.asyncSpanGet(b, "component"));
        assertEquals(2, lt().getAsyncTable().size());
    }

    @Test
    public void handOffIsMovedToo() throws Exception {
        Object a = new Object(), b = new Object();
        spy.add(spy.instance("handoff").onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0),
                (com.jitlogic.zorka.api.SpyProcessor) r -> {
                    tracer.handOffContext(r.get("KEY"));
                    return r;
                }).include(spy.byMethod(FIX, "inSpanDropped")));
        fx = com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate(agentInstance.getClassTransformer(), FIX);
        invoke(fx, "inSpanDropped", a, null);

        tracer.asyncSpanRekey(a, b);

        assertNull(lt().getAsyncTable().get(a));
        assertTrue(lt().getAsyncTable().get(b) instanceof com.jitlogic.zorka.core.spy.ltracer.HandOff);
    }

    @Test
    public void concurrentEndsThroughBothKeysDuringARekeyEndTheSpanExactlyOnce() throws Exception {
        TraceMarker.setMinTraceTime(0);
        final int rounds = 1000;
        for (int i = 0; i < rounds; i++) {
            final Object a = new Object(), b = new Object();
            tracer.asyncSpanBegin("t", a);
            final CyclicBarrier go = new CyclicBarrier(3);
            Thread rekey = new Thread(() -> { await(go); tracer.asyncSpanRekey(a, b); });
            Thread endA = new Thread(() -> { await(go); tracer.asyncSpanEnd(a, null); });
            Thread endB = new Thread(() -> { await(go); tracer.asyncSpanEnd(b, null); });
            rekey.start(); endA.start(); endB.start();
            rekey.join(); endA.join(); endB.join();
            tracer.asyncSpanEnd(b, null); // ends it when the rekey came after the end through B
            assertEquals("round " + i, i + 1, out.size());
            assertEquals("round " + i, 0, lt().getAsyncTable().size());
        }
    }

    private static void await(CyclicBarrier b) {
        try {
            b.await();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
