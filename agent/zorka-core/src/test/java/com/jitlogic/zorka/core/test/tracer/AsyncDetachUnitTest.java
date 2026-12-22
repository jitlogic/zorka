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

import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicException;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.spy.support.AsyncDetachFixture;
import com.jitlogic.zorka.core.test.spy.support.HandOffTask;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** {@code asyncDetach}: a thread's Span kept open past its frame as the Async Span of a key. */
public class AsyncDetachUnitTest extends AsyncSpanTestBase {

    private static final String DFIX = AsyncDetachFixture.class.getName();
    private static final String TASK = HandOffTask.class.getName();

    private Object dfx;

    @Before
    public void setUpDetach() throws Exception {
        tracer.include(spy.byMethod(DFIX, "serve*"), spy.byMethod(DFIX, "outer*"), spy.byMethod(DFIX, "nested"),
                spy.byMethod(DFIX, "inner"),
                spy.byMethod(DFIX, "noSpan"), spy.byMethod(DFIX, "submit"), spy.byMethod(DFIX, "work"),
                spy.byMethod(TASK, "*"));

        detaching("serve", tracer.begin("P", 0));
        detaching("serveFail", tracer.begin("P", 0));
        detaching("serveNested", tracer.begin("N", 0));
        detaching("serveHandOff", tracer.begin("P"));
        detaching("serveHandOffSubmit", tracer.begin("P"), tracer.flags(TracerLib.SUBMIT_TRACE));
        detaching("noSpan");
        detaching("untraced");
        spy.add(spy.instance("serveCallsUntraced").onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0))
                .include(spy.byMethod(DFIX, "serveCallsUntraced")));
        spy.add(spy.instance("outer").onEnter(tracer.begin("O", 0)).include(spy.byMethod(DFIX, "outer")));
        spy.add(spy.instance("outerEarly").onEnter(tracer.begin("O", 0)).include(spy.byMethod(DFIX, "outerEarly")));
        spy.add(spy.instance("serveEarly").onEnter(tracer.begin("N", 0)).include(spy.byMethod(DFIX, "serveEarly")));
        spy.add(spy.instance("inner").onEnter(tracer.begin("I", 0)).include(spy.byMethod(DFIX, "inner")));
        spy.add(spy.instance("serveDirect").onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0))
                .onReturn((SpyProcessor) rec -> {
                    tracer.asyncSpanDetach(rec.get("KEY"));
                    return rec;
                }).include(spy.byMethod(DFIX, "serveDirect")));
        spy.add(spy.instance("serveLatched").onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0))
                .onReturn(tracer.asyncDetach("KEY"), (SpyProcessor) rec -> {
                    endOnAnotherThread(rec.get("KEY"));
                    return rec;
                }).include(spy.byMethod(DFIX, "serveLatched")));
        spy.add(spy.instance("serveRouted").onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0), (SpyProcessor) rec -> {
                    tracer.newAttr("route", "/r");
                    return rec;
                }).onReturn(tracer.asyncDetach("KEY"), (SpyProcessor) rec -> {
                    getOnAnotherThreadAndEnd(rec.get("KEY"));
                    return rec;
                }).include(spy.byMethod(DFIX, "serveRouted")));
        spy.add(spy.instance("submit").onEnter(spy.fetchArg("TASK", 1), tracer.handOff("TASK"))
                .include(spy.byMethod(DFIX, "submit")));
        spy.add(spy.instance("work").onEnter(spy.fetchArg("KEY", 1), tracer.resume("KEY", "work"))
                .include(spy.byMethod(DFIX, "work")));
        spy.add(spy.instance("run").onEnter(spy.fetchArg("THIS", 0), tracer.resume("THIS", "worker"))
                .include(spy.byMethod(TASK, "run")));

        dfx = instantiate(agentInstance.getClassTransformer(), DFIX);
    }

    private void detaching(String method, SpyProcessor... begin) {
        SpyDefArg[] enter = new SpyDefArg[begin.length + 1];
        enter[0] = spy.fetchArg("KEY", 1);
        System.arraycopy(begin, 0, enter, 1, begin.length);
        spy.add(spy.instance(method).onEnter(enter)
                .onReturn(tracer.asyncDetach("KEY")).onError(tracer.asyncDetach("KEY"))
                .include(spy.byMethod(DFIX, method)));
    }

    private void endOnAnotherThread(final Object key) {
        Thread t = new Thread(() -> {
            tracer.asyncSpanAttr(key, "late", "attr");
            tracer.asyncSpanEnd(key, null);
        });
        t.start();
        try {
            t.join(10000);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    private final java.util.List<Object> got = new java.util.ArrayList<>();

    private void getOnAnotherThreadAndEnd(final Object key) {
        Thread t = new Thread(() -> {
            got.add(tracer.asyncSpanGet(key, "route"));
            got.add(tracer.asyncSpanEnd(key, null));
        });
        t.start();
        try {
            t.join(10000);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    private LTracer lt() {
        return (LTracer) agentInstance.getTracer();
    }

    private void endOn(final Object key, final String attr) throws Exception {
        Thread t = new Thread(() -> {
            tracer.asyncSpanAttr(key, "myattr", attr);
            tracer.asyncSpanEnd(key, null);
        });
        t.start();
        t.join(10000);
    }

    @Test
    public void detachedSpanIsEmittedOnceOnlyAfterTheEndOnAnotherThreadWithItsCallTree() throws Exception {
        Object key = new Object();
        long begun = count(AgentDiagnostics.ASYNC_BEGUN), ended = count(AgentDiagnostics.ASYNC_ENDED);
        long t0 = System.nanoTime();

        invoke(dfx, "serve", key, 2L);
        assertEquals("not submitted at return", 0, out.size());
        assertEquals(begun + 1, count(AgentDiagnostics.ASYNC_BEGUN));
        Thread.sleep(10);
        endOn(key, "other thread");
        long elapsed = System.nanoTime() - t0;
        tracer.asyncSpanEnd(key, null); // a second end: nothing

        assertEquals(1, out.size());
        TraceRecord span = out.get(0);
        assertEquals("P", name(span.getTraceId()));
        assertEquals("serve", name(span.getMethodId()));
        assertTrue("call tree", span.numChildren() >= 1);
        assertEquals("nested", name(span.getChild(0).getMethodId()));
        assertEquals("other thread", span.getAttr(sid("myattr")));
        assertTrue("took " + span.getDuration() + " of " + elapsed,
                span.getDuration() >= 12 * MS && Math.abs(elapsed - span.getDuration()) <= 20 * MS);
        assertTrue(span.getMarker().hasFlag(TraceMarker.SENT_MARK));
        assertEquals(ended + 1, count(AgentDiagnostics.ASYNC_ENDED));
        assertEquals(0, lt().getAsyncTable().size());
    }

    @Test
    public void directFormDetachesTheInnermostMethodCallsSpan() throws Exception {
        Object key = new Object();
        invoke(dfx, "serveDirect", key, 2L);
        assertEquals(0, out.size());

        tracer.asyncSpanEnd(key, null);

        assertEquals(1, out.size());
        assertEquals("serveDirect", name(out.get(0).getMethodId()));
    }

    @Test
    public void spanDetachedOnTheErrorPathKeepsItsExceptionAndIsEmittedAtTheEnd() throws Exception {
        Object key = new Object();
        Object r = invoke(dfx, "serveFail", key, 2L);
        assertTrue(r instanceof IllegalStateException);
        assertEquals(0, out.size());

        tracer.asyncSpanEnd(key, null);

        assertEquals(1, out.size());
        TraceRecord span = out.get(0);
        assertTrue(span.getException() instanceof SymbolicException);
        assertTrue(span.getMarker().hasFlag(TraceMarker.ERROR_MARK));
    }

    @Test
    public void endBetweenDetachAndReturnIsEmittedOnceAtTheReturnWithItsAttribute() throws Exception {
        Object key = new Object();

        invoke(dfx, "serveLatched", key, 2L);

        assertEquals(1, out.size());
        assertEquals("attr", out.get(0).getAttr(sid("late")));
        assertEquals(0, lt().getAsyncTable().size());
        tracer.asyncSpanEnd(key, null);
        assertEquals(1, out.size());
    }

    @Test
    public void getBetweenDetachAndReturnSeesAnAttributeSetBeforeTheDetach() throws Exception {
        Object key = new Object();

        invoke(dfx, "serveRouted", key, 2L);

        assertEquals("/r", got.get(0));
        assertTrue("ended while attached", (Long) got.get(1) > 0);
        assertEquals(1, out.size());
        assertEquals("/r", out.get(0).getAttr(sid("route")));
    }

    @Test
    public void resumeBetweenDetachAndEndIsAChildOfTheDetachedSpan() throws Exception {
        final Object key = new Object();
        invoke(dfx, "serve", key, 2L);

        onThreadOf(dfx, "work", key);
        tracer.asyncSpanEnd(key, null);

        assertEquals(2, out.size());
        TraceRecord p = null, w = null;
        for (TraceRecord tr : out) {
            if ("P".equals(name(tr.getTraceId()))) p = tr;
            if ("work".equals(name(tr.getTraceId()))) w = tr;
        }
        assertNotNull(p);
        assertNotNull(w);
        DTraceContext pc = p.getMarker().getDstate(), wc = w.getMarker().getDstate();
        assertEquals(pc.getSpanId(), wc.getParentId());
        assertEquals(pc.getTraceIdHex(), wc.getTraceIdHex());
    }

    @Test
    public void detachedSpanPastTheTimeoutIsNeverEmittedAndCountedExpired() throws Exception {
        final AtomicLong clock = new AtomicLong(System.nanoTime());
        lt().setAsyncTable(new AsyncTable(100, 1000 * MS, clock::get));
        long expired = count(AgentDiagnostics.ASYNC_EXPIRED);
        Object key = new Object();
        invoke(dfx, "serve", key, 2L);

        clock.addAndGet(1001 * MS);
        assertEquals(-1L, tracer.asyncSpanEnd(key, null));

        assertEquals(0, out.size());
        assertEquals(expired + 1, count(AgentDiagnostics.ASYNC_EXPIRED));
    }

    @Test
    public void detachedSpanWithATimeoutOfItsOwnIsEmittedPastTheTableTimeout() throws Exception {
        final AtomicLong clock = new AtomicLong(System.nanoTime());
        lt().setAsyncTable(new AsyncTable(100, 1000 * MS, clock::get));
        long expired = count(AgentDiagnostics.ASYNC_EXPIRED);
        Object key = new Object();
        invoke(dfx, "serve", key, 2L);
        tracer.asyncSpanTimeout(key, 5000);
        tracer.asyncSpanTimeout(null, 5000);

        clock.addAndGet(1001 * MS);
        assertTrue(tracer.asyncSpanEnd(key, null) >= 0);

        assertEquals(1, out.size());
        assertEquals(expired, count(AgentDiagnostics.ASYNC_EXPIRED));
    }

    @Test
    public void detachedOwnerBelowTheMinimumTimeIsDroppedWithItsPendingMember() throws Exception {
        TraceMarker.setMinTraceTime(10000 * MS);
        Object key = new Object();
        Runnable task = (Runnable) instantiate(agentInstance.getClassTransformer(), TASK, null, 1L);
        long dropped = count(AgentDiagnostics.TRACES_DROPPED);

        invoke(dfx, "serveHandOff", key, task, 2L);
        onThreadOf(task, "run");
        assertEquals(0, out.size());
        tracer.asyncSpanEnd(key, null);

        assertEquals(0, out.size());
        assertEquals(dropped + 2, count(AgentDiagnostics.TRACES_DROPPED));
    }

    @Test
    public void detachedOwnerWithSubmitTraceIsSubmittedWithItsPendingMember() throws Exception {
        TraceMarker.setMinTraceTime(10000 * MS);
        Object key = new Object();
        Runnable task = (Runnable) instantiate(agentInstance.getClassTransformer(), TASK, null, 1L);

        invoke(dfx, "serveHandOffSubmit", key, task, 2L);
        onThreadOf(task, "run");
        assertEquals("the member waits for its owner", 0, out.size());
        tracer.asyncSpanEnd(key, null);

        assertEquals(2, out.size());
        assertEquals("P", name(out.get(0).getTraceId()));
        assertEquals("worker", name(out.get(1).getTraceId()));
        assertEquals(out.get(0).getMarker().getDstate().getSpanId(), out.get(1).getMarker().getDstate().getParentId());
    }

    @Test
    public void detachedNestedSpanLeavesItsParentsCallTreeAndIsAMemberOfItsGroup() throws Exception {
        Object key = new Object();

        invoke(dfx, "outer", key, 2L);
        assertEquals("the outer Span goes out at its return", 1, out.size());
        TraceRecord o = out.get(0);
        assertEquals("O", name(o.getTraceId()));
        for (int i = 0; i < o.numChildren(); i++) {
            assertNotEquals("serveNested", name(o.getChild(i).getMethodId()));
        }
        tracer.asyncSpanEnd(key, null);

        assertEquals(2, out.size());
        TraceRecord n = out.get(1);
        assertEquals("N", name(n.getTraceId()));
        assertTrue(n.numChildren() >= 1);
        assertEquals(o.getMarker().getDstate().getSpanId(), n.getMarker().getDstate().getParentId());
    }

    @Test
    public void nestedDetachOnAFullTableLeavesTheNormalSubmit() throws Exception {
        lt().setAsyncTable(new AsyncTable(1, 60000 * MS, System::nanoTime));
        tracer.asyncSpanBegin("filler", new Object());
        long begun = count(AgentDiagnostics.ASYNC_BEGUN);
        Object key = new Object();

        invoke(dfx, "outer", key, 2L);

        assertEquals("nothing detached", begun, count(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals(1, lt().getAsyncTable().size());
        assertSpanEmittedOnceAndInItsParentOnceAtMost("N", "O", "serveNested");
    }

    @Test
    public void abandonedNestedDetachLeavesTheNormalSubmitAndCountsExpiredAtTheEnd() throws Exception {
        long begun = count(AgentDiagnostics.ASYNC_BEGUN), ended = count(AgentDiagnostics.ASYNC_ENDED),
                expired = count(AgentDiagnostics.ASYNC_EXPIRED);
        Object key = new Object();

        invoke(dfx, "outerEarly", key, (Runnable) () -> tracer.asyncSpanDetach(key));

        assertEquals(begun + 1, count(AgentDiagnostics.ASYNC_BEGUN));
        assertSpanEmittedOnceAndInItsParentOnceAtMost("N", "O", "serveEarly");
        int emitted = out.size();

        assertEquals("an abandoned Span ends nothing", -1L, tracer.asyncSpanEnd(key, null));
        assertEquals(emitted, out.size());
        assertEquals(ended, count(AgentDiagnostics.ASYNC_ENDED));
        assertEquals(expired + 1, count(AgentDiagnostics.ASYNC_EXPIRED));
        assertEquals(0, lt().getAsyncTable().size());
    }

    /** The Span went out as a nested Span that was never detached: once, at most once in its parent, no member. */
    private void assertSpanEmittedOnceAndInItsParentOnceAtMost(String span, String parent, String method) {
        int spans = 0, inParent = 0;
        for (TraceRecord tr : out) {
            if (span.equals(name(tr.getTraceId()))) {
                spans++;
                assertNull("Span " + span + " is no group member", tr.getMarker().getGroup());
            }
            if (parent.equals(name(tr.getTraceId()))) {
                for (int i = 0; i < tr.numChildren(); i++) {
                    if (method.equals(name(tr.getChild(i).getMethodId()))) {
                        inParent++;
                    }
                }
            }
        }
        assertEquals("records of Span " + span + " in " + out.size(), 1, spans);
        assertTrue("children " + method + " of " + parent, inParent <= 1);
    }

    @Test
    public void nullKeyLeavesTheNormalSubmit() throws Exception {
        invoke(dfx, "serve", null, 2L);

        assertEquals(1, out.size());
        assertEquals(0, lt().getAsyncTable().size());
    }

    @Test
    public void frameWithoutABegunSpanDetachesNothing() throws Exception {
        Object key = new Object();
        invoke(dfx, "noSpan", key);
        invoke(dfx, "serveCallsUntraced", key);

        assertEquals("P is submitted as usual", 1, out.size());
        assertEquals("serveCallsUntraced", name(out.get(0).getMethodId()));
        assertEquals(0, lt().getAsyncTable().size());
    }

    @Test
    public void keyWithAnOpenAsyncSpanLeavesTheNormalSubmit() throws Exception {
        Object key = new Object();
        tracer.asyncSpanBegin("other", key);

        invoke(dfx, "serve", key, 2L);

        assertEquals(1, out.size());
        assertEquals("P", name(out.get(0).getTraceId()));
        assertEquals("other", tracer.asyncSpanGet(key, "component"));
    }

    @Test
    public void threadHandlerKeepsWorkingAfterADetach() throws Exception {
        Object key = new Object();
        invoke(dfx, "serve", key, 2L);
        invoke(dfx, "serve", null, 2L);

        assertEquals(1, out.size());
        tracer.asyncSpanEnd(key, null);
        assertEquals(2, out.size());
        assertNotSame(out.get(0), out.get(1));
    }

    private void onThreadOf(final Object target, final String method, final Object... args) throws Exception {
        Thread t = new Thread(() -> {
            try {
                invoke(target, method, args);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        t.start();
        t.join(10000);
        assertFalse(t.isAlive());
    }
}
