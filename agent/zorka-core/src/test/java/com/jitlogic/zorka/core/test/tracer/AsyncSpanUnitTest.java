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
import com.jitlogic.zorka.common.tracedata.*;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.Test;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** Async Spans through real Probes: processors, direct calls, ids, attributes and errors. */
public class AsyncSpanUnitTest extends AsyncSpanTestBase {

    @Test
    public void asyncSpanBegunInASpanAndEndedOnAnotherThreadIsOneChildRecordOfThatSpansTrace() throws Exception {
        Object key = new Object();
        long begun = count(AgentDiagnostics.ASYNC_BEGUN), ended = count(AgentDiagnostics.ASYNC_ENDED);
        long t0 = System.nanoTime();

        invoke(fx, "inSpanKept", key, null);
        assertEquals("the Span itself", 1, out.size());
        Thread.sleep(25);
        onThread("attr", key, "hello");
        onThread("end", key, null);
        long elapsed = System.nanoTime() - t0;

        assertEquals(2, out.size());
        TraceRecord parent = out.get(0), span = out.get(1);
        DTraceContext pc = parent.getMarker().getDstate(), sc = span.getMarker().getDstate();

        assertNotNull("tracer.distributed is off, yet the parent has ids", pc);
        assertTrue(pc.getSpanId() != 0);
        assertEquals(pc.getTraceId1(), sc.getTraceId1());
        assertEquals(pc.getTraceId2(), sc.getTraceId2());
        assertEquals(pc.getSpanId(), sc.getParentId());
        assertTrue(sc.getSpanId() != 0 && sc.getSpanId() != pc.getSpanId());

        assertEquals("async", name(span.getTraceId()));
        assertEquals("async", span.getAttr(sid("component")));
        assertEquals("hello", span.getAttr(sid("myattr")));
        assertEquals(0, span.numChildren());
        assertEquals(1, span.getCalls());
        assertTrue("took " + span.getDuration(), span.getDuration() >= 20 * MS && span.getDuration() <= elapsed);
        assertEquals(FIX, name(span.getClassId()));
        assertEquals("inSpanKept", name(span.getMethodId()));
        assertFalse(span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertTrue(span.getMarker().hasFlag(TraceMarker.SENT_MARK));

        assertEquals(begun + 1, count(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals(ended + 1, count(AgentDiagnostics.ASYNC_ENDED));
    }

    @Test
    public void asyncSpanEndedWithAThrowableIsAnErrorWithTheRecordedException() throws Exception {
        Object key = new Object();
        invoke(fx, "inSpanKept", key, null);

        onThread("end", key, new IllegalStateException("boom"));

        TraceRecord span = out.get(1);
        assertTrue(span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertTrue(span.getException() instanceof SymbolicException);
        assertEquals("boom", ((SymbolicException) span.getException()).getMessage());
        assertEquals("java.lang.IllegalStateException", name(((SymbolicException) span.getException()).getClassId()));
        assertEquals(1, span.getErrors());
    }

    @Test
    public void asyncSpanEndedWithAnyOtherValueIsAnErrorWithoutAnException() throws Exception {
        Object key = new Object();
        invoke(fx, "inSpanKept", key, null);

        onThread("end", key, "HTTP 500");

        TraceRecord span = out.get(1);
        assertTrue(span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertNull(span.getException());
    }

    @Test
    public void asyncSpanEndedWithNullOrFalseIsNoError() throws Exception {
        Object k1 = new Object(), k2 = new Object();
        invoke(fx, "inSpanKept", k1, null);
        invoke(fx, "inSpanKept", k2, null);

        onThread("end", k1, null);
        onThread("end", k2, Boolean.FALSE);

        assertEquals(4, out.size());
        assertFalse(out.get(2).getMarker().hasFlag(TraceMarker.ERROR_MARK));
        assertFalse(out.get(3).getMarker().hasFlag(TraceMarker.ERROR_MARK));
    }

    @Test
    public void asyncSpanBegunInNoSpanIsARootSpanWithItsOwnTraceIds() throws Exception {
        TraceMarker.setMinTraceTime(0); // a root Async Span is kept by its own duration
        Object key = new Object();

        invoke(fx, "root", key);
        onThread("end", key, null);

        assertEquals(1, out.size());
        DTraceContext sc = out.get(0).getMarker().getDstate();
        assertEquals(0, sc.getParentId());
        assertTrue(sc.getSpanId() != 0 && sc.getTraceId1() != 0 && sc.getTraceId2() != 0);
        assertEquals("rootspan", name(out.get(0).getTraceId()));
        assertEquals(FIX, name(out.get(0).getClassId()));
        assertEquals("root", name(out.get(0).getMethodId()));
    }

    @Test
    public void directFormsBehaveLikeTheProcessors() throws Exception {
        Object key = new Object();
        invoke(fx, "inSpanDirect", key, null);

        tracer.asyncSpanAttr(key, "myattr", "direct value");
        tracer.asyncSpanEnd(key, new RuntimeException("x"));

        assertEquals(2, out.size());
        TraceRecord span = out.get(1);
        assertEquals("direct", name(span.getTraceId()));
        assertEquals("direct value", span.getAttr(sid("myattr")));
        assertEquals("the innermost Method Call of the calling thread", "inSpanDirect", name(span.getMethodId()));
        assertEquals(out.get(0).getMarker().getDstate().getSpanId(), span.getMarker().getDstate().getParentId());
        assertTrue(span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
    }

    @Test
    public void directFormInNoMethodCallNamesTheKeyClass() {
        TraceMarker.setMinTraceTime(0);
        Object key = new StringBuilder("k");

        tracer.asyncSpanBegin("plain", key);
        tracer.asyncSpanEnd(key, null);

        assertEquals(1, out.size());
        assertEquals("plain", name(out.get(0).getTraceId()));
        assertEquals("java.lang.StringBuilder", name(out.get(0).getClassId()));
        assertEquals("async", name(out.get(0).getMethodId()));
        assertEquals(0, out.get(0).getMarker().getDstate().getParentId());
    }

    @Test
    public void nullKeyBeginsNothingAndEndOfUnknownKeyIsIgnored() throws Exception {
        long begun = count(AgentDiagnostics.ASYNC_BEGUN), ended = count(AgentDiagnostics.ASYNC_ENDED);

        tracer.asyncSpanBegin("x", null);
        tracer.asyncSpanAttr(null, "a", "b");
        tracer.asyncSpanEnd(null, null);
        tracer.asyncSpanAttr(new Object(), "a", "b");
        tracer.asyncSpanEnd(new Object(), null);

        assertEquals(begun, count(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals(ended, count(AgentDiagnostics.ASYNC_ENDED));
        assertEquals(0, out.size());
    }

    @Test
    public void secondBeginOnAnOpenKeyIsNoOp() throws Exception {
        Object key = new Object();
        long begun = count(AgentDiagnostics.ASYNC_BEGUN);

        invoke(fx, "inSpanKept", key, null);
        invoke(fx, "inSpanKept", key, null);
        onThread("end", key, null);
        onThread("end", key, null); // already ended: nothing

        assertEquals(begun + 1, count(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals("two Spans P and one Async Span", 3, out.size());
        assertEquals("async", name(out.get(2).getTraceId()));
        assertEquals("P", name(out.get(0).getTraceId()));
        assertEquals("P", name(out.get(1).getTraceId()));
    }

    @Test
    public void parentWithADroppedContextMakesARootSpan() throws Exception {
        // A context without span id is what an incoming "do not sample" header leaves on the Span
        TraceMarker.setMinTraceTime(0);
        final Object key = new Object();
        spy.add(spy.instance("dropped").onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0),
                (com.jitlogic.zorka.api.SpyProcessor) rec -> {
                    ((LTracer) agentInstance.getTracer()).getLtHandler()
                            .setDTraceState(new DTraceContext(0, 0, 0, 0, 0, 0x200));
                    tracer.asyncSpanBegin("async", rec.get("KEY"));
                    return rec;
                }).include(spy.byMethod(FIX, "inSpanDropped")));
        fx = instantiate(agentInstance.getClassTransformer(), FIX);

        invoke(fx, "inSpanDropped", key, null);
        tracer.asyncSpanEnd(key, null);

        TraceRecord span = out.get(out.size() - 1);
        assertEquals(0, span.getMarker().getDstate().getParentId());
        assertTrue(span.getMarker().getDstate().getTraceId1() != 0);
    }

    @Test
    public void tracerAsyncBoundsDefaultToTheDocumentedValues() {
        LTracer lt = (LTracer) agentInstance.getTracer();

        assertEquals(10000, lt.getAsyncTable().getMax());
        assertEquals(300000L * MS, lt.getAsyncTable().getTimeoutNanos());
    }
}
