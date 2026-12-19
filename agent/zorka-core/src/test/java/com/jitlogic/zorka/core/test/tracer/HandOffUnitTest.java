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

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.After;
import org.junit.Assume;
import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static com.jitlogic.zorka.common.stats.AgentDiagnostics.*;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** Context hand-off through real Probes: submit point → worker thread → child Span with a Call Tree. */
public class HandOffUnitTest extends HandOffTestBase {

    private final RecordingPool pool = new RecordingPool();

    @After
    public void shutdownPool() {
        pool.shutdownNow();
    }

    private void assertChildOf(TraceRecord parent, TraceRecord child) {
        assertEquals("P", name(parent.getTraceId()));
        assertEquals("worker", name(child.getTraceId()));
        assertEquals(parent.getMarker().getDstate().getTraceId1(), child.getMarker().getDstate().getTraceId1());
        assertEquals(parent.getMarker().getDstate().getTraceId2(), child.getMarker().getDstate().getTraceId2());
        assertEquals(parent.getMarker().getDstate().getSpanId(), child.getMarker().getDstate().getParentId());
        assertTrue(child.getMarker().getDstate().getSpanId() != 0);
        assertTrue(child.getMarker().getDstate().getSpanId() != parent.getMarker().getDstate().getSpanId());
        assertEquals("the nested 2 ms Method Call", 1, child.numChildren());
        assertEquals("nested", name(child.getChild(0).getMethodId()));
        assertTrue(child.getChild(0).getDuration() >= 2 * MS);
    }

    @Test
    public void poolWorkerMakesAChildSpanOfTheSubmitter() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutor", pool, task);
        pool.awaitTask();

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(2, recs.size());
        assertSame("the very Runnable the fixture submitted", task, pool.received);
        TraceRecord parent = ofType(recs, "P").get(0), child = ofType(recs, "worker").get(0);
        assertChildOf(parent, child);
        assertEquals("run", name(child.getMethodId()));
        assertEquals(handOffs0 + 1, count(HAND_OFFS));
        assertEquals(resumes0 + 1, count(RESUMES));
        assertEquals(misses0, count(RESUME_MISSES));
    }

    @Test
    public void aResumedSpanHandsOffAgainToAGrandchild() throws Exception {
        invoke(fx, "viaExecutor", pool, newRelay(pool, newTask()));
        pool.awaitTask();
        pool.awaitTask();

        List<TraceRecord> recs = awaitRecords(3);
        assertEquals(3, recs.size());
        TraceRecord root = parent(recs), relay = ofType(recs, "relay").get(0), grandchild = child(recs);
        assertEquals(root.getMarker().getDstate().getSpanId(), relay.getMarker().getDstate().getParentId());
        assertEquals(relay.getMarker().getDstate().getSpanId(), grandchild.getMarker().getDstate().getParentId());
        assertEquals(root.getMarker().getDstate().getTraceId1(), grandchild.getMarker().getDstate().getTraceId1());
        assertEquals(root.getMarker().getDstate().getTraceId2(), grandchild.getMarker().getDstate().getTraceId2());
        assertSame("the grandchild joined the group of the root", root.getMarker().getGroup(),
                grandchild.getMarker().getGroup());
        assertEquals(handOffs0 + 2, count(HAND_OFFS));
        assertEquals(resumes0 + 2, count(RESUMES));
    }

    private boolean hasMethod(TraceRecord record, String method) {
        for (int i = 0; i < record.numChildren(); i++) {
            TraceRecord c = record.getChild(i);
            if (method.equals(name(c.getMethodId())) || hasMethod(c, method)) {
                return true;
            }
        }
        return false;
    }

    private TraceRecord parent(List<TraceRecord> recs) {
        return ofType(recs, "P").get(0);
    }

    private TraceRecord child(List<TraceRecord> recs) {
        return ofType(recs, "worker").get(0);
    }

    @Test
    public void newPlatformThreadMakesAChildSpanOfTheSubmitter() throws Exception {
        Runnable task = newTask();

        Thread t = (Thread) invoke(fx, "viaThread", task);
        t.join(10000);

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(2, recs.size());
        assertChildOf(parent(recs), child(recs));
        assertEquals(handOffs0 + 1, count(HAND_OFFS));
        assertEquals(resumes0 + 1, count(RESUMES));
    }

    @Test
    public void virtualThreadMakesAChildSpanOfTheSubmitter() throws Exception {
        try {
            Thread.class.getMethod("startVirtualThread", Runnable.class);
        } catch (NoSuchMethodException e) {
            Assume.assumeTrue("no virtual threads on this JDK", false);
        }
        Runnable task = newTask();

        Thread t = (Thread) invoke(fx, "viaVirtualThread", task);
        t.join(10000);

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(2, recs.size());
        assertChildOf(parent(recs), child(recs));
        assertEquals(resumes0 + 1, count(RESUMES));
    }

    @Test
    public void theSameTaskRunTwiceMakesTwoChildSpans() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutor", pool, task);
        pool.awaitTask();
        pool.execute(task);
        pool.awaitTask();

        List<TraceRecord> recs = awaitRecords(3);
        List<TraceRecord> children = ofType(recs, "worker");
        assertEquals(2, children.size());
        long parentSpan = parent(recs).getMarker().getDstate().getSpanId();
        assertEquals(parentSpan, children.get(0).getMarker().getDstate().getParentId());
        assertEquals(parentSpan, children.get(1).getMarker().getDstate().getParentId());
        assertNotEquals(children.get(0).getMarker().getDstate().getSpanId(),
                children.get(1).getMarker().getDstate().getSpanId());
        assertEquals(handOffs0 + 1, count(HAND_OFFS));
        assertEquals(resumes0 + 2, count(RESUMES));
    }

    @Test
    public void aNewerHandOffRebindsTheKeyToTheNewerParent() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutorKept", DISCARD, task);
        invoke(fx, "viaExecutorKept", DISCARD, task);
        invoke(task, "run");

        List<TraceRecord> recs = awaitRecords(3);
        List<TraceRecord> parents = ofType(recs, "P");
        assertEquals(2, parents.size());
        assertNotEquals(parents.get(0).getMarker().getDstate().getSpanId(),
                parents.get(1).getMarker().getDstate().getSpanId());
        assertEquals(parents.get(1).getMarker().getDstate().getSpanId(),
                child(recs).getMarker().getDstate().getParentId());
        assertEquals(handOffs0 + 2, count(HAND_OFFS));
    }

    @Test
    public void aKeyHoldingAnAsyncSpanResumesAsAChildOfThatSpan() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutorAsync", pool, task);
        pool.awaitTask();
        tracer.asyncSpanEnd(task, null);
        long misses = count(RESUME_MISSES);
        pool.execute(task);
        pool.awaitTask();

        List<TraceRecord> recs = awaitRecords(3);
        assertEquals("P, worker, async: the second run made no Span", 3, recs.size());
        TraceRecord async = ofType(recs, "async").get(0);
        assertEquals(async.getMarker().getDstate().getSpanId(), child(recs).getMarker().getDstate().getParentId());
        assertEquals(parent(recs).getMarker().getDstate().getSpanId(), async.getMarker().getDstate().getParentId());
        assertEquals(resumes0 + 1, count(RESUMES));
        assertEquals("after asyncEnd the key serves no resume", misses + 1, count(RESUME_MISSES));
        assertEquals("the Async Span kept its key", handOffs0, count(HAND_OFFS));
    }

    @Test
    public void aKeyHoldingAnAsyncSpanKeepsItOnALaterHandOff() throws Exception {
        Runnable task = newTask();
        tracer.asyncSpanBegin("a", task); // a Root Span

        invoke(fx, "viaExecutor", pool, task);
        pool.awaitTask();
        tracer.asyncSpanEnd(task, null);

        List<TraceRecord> recs = awaitRecords(3);
        TraceRecord async = ofType(recs, "a").get(0);
        assertEquals(async.getMarker().getDstate().getSpanId(), child(recs).getMarker().getDstate().getParentId());
        assertEquals(handOffs0, count(HAND_OFFS));
    }

    @Test
    public void anUnboundKeyMakesNoSpanAndIsCountedAsAMiss() throws Exception {
        Runnable task = newTask();

        invoke(task, "run");

        assertEquals(0, records().size());
        assertEquals(misses0 + 1, count(RESUME_MISSES));
        assertEquals(resumes0, count(RESUMES));
    }

    @Test
    public void anExpiredHandOffMakesNoSpanAndIsCountedAsExpired() throws Exception {
        final AtomicLong clock = new AtomicLong(1000 * MS);
        ((LTracer) agentInstance.getTracer()).setAsyncTable(new AsyncTable(100, 1000 * MS, clock::get));
        Runnable task = newTask();

        invoke(fx, "viaExecutorKept", DISCARD, task);
        clock.addAndGet(1001 * MS);
        invoke(task, "run");

        assertEquals("only the submitter's Span", 1, records().size());
        assertEquals(misses0 + 1, count(RESUME_MISSES));
        assertEquals(expired0 + 1, count(ASYNC_EXPIRED));
        assertEquals(resumes0, count(RESUMES));
    }

    @Test
    public void aThreadAlreadyInATraceAddsNoSpan() throws Exception {
        Runnable task = newTask();

        invoke(fx, "inline", task);

        List<TraceRecord> recs = records();
        assertEquals(1, recs.size());
        assertEquals("P", name(recs.get(0).getTraceId()));
        assertTrue("the task's work is in the submitter's own Call Tree", hasMethod(recs.get(0), "nested"));
        assertEquals(handOffs0 + 1, count(HAND_OFFS));
        assertEquals(resumes0, count(RESUMES));
        assertEquals(misses0, count(RESUME_MISSES));
    }

    @Test
    public void aDroppedContextBindsNothing() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutorDropped", DISCARD, task);
        invoke(task, "run");

        assertEquals(handOffs0, count(HAND_OFFS));
        assertEquals(misses0 + 1, count(RESUME_MISSES));
    }

    @Test
    public void nullKeysAndCallsOutsideATraceDoNothing() throws Exception {
        tracer.handOffContext(null);
        tracer.resumeContext(null, "worker");
        tracer.handOffContext(new Object()); // no current Span

        assertEquals(handOffs0, count(HAND_OFFS));
        assertEquals(resumes0, count(RESUMES));
        assertEquals(misses0, count(RESUME_MISSES));
        assertEquals(0, records().size());
    }

    @Test
    public void resumeSubstitutesRecordFieldsInTheTraceType() throws Exception {
        final Runnable task = newTask();

        invoke(fx, "viaExecutorKept", DISCARD, task);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    invoke(task, "typed");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
        t.start();
        t.join(10000);

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(1, ofType(recs, "worker-pool").size());
    }

    @Test
    public void directCallFormsDoWhatTheProcessorsDo() throws Exception {
        final Runnable task = newTask();

        invoke(fx, "viaExecutorDirect", DISCARD, task);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    invoke(task, "direct");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        });
        t.start();
        t.join(10000);

        List<TraceRecord> recs = awaitRecords(2);
        assertEquals(2, recs.size());
        assertChildOf(parent(recs), child(recs));
        assertEquals("direct", name(child(recs).getMethodId()));
    }
}
