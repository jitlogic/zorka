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

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static com.jitlogic.zorka.common.stats.AgentDiagnostics.*;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** The options of {@code resume}: the queue wait attribute and the one-shot hand-off, on a table with a test clock. */
public class HandOffResumeOptionsUnitTest extends HandOffTestBase {

    private static final String WAIT = "async.queue.wait";

    private final AtomicLong clock = new AtomicLong(1000 * MS);
    private AsyncTable table;

    /** What {@code resumeContext} returned in the Probe of {@code once()}, in call order. */
    private final List<Boolean> begun = Collections.synchronizedList(new ArrayList<Boolean>());

    @Before
    public void setUpOptions() {
        table = new AsyncTable(100, 1000 * MS, clock::get);
        ((LTracer) agentInstance.getTracer()).setAsyncTable(table);
        spy.add(spy.instance("timed").onEnter(spy.fetchArg("THIS", 0), tracer.resume("THIS", "worker", WAIT, false))
                .include(spy.byMethod(TASK, "timed")));
        spy.add(spy.instance("once").onEnter(spy.fetchArg("THIS", 0), (SpyProcessor) rec -> {
            begun.add(tracer.resumeContext(rec.get("THIS"), "worker", WAIT, true));
            return rec;
        }).include(spy.byMethod(TASK, "once")));
    }

    private Object attr(TraceRecord r, String name) {
        return r.getAttr(symbols.symbolId(name));
    }

    private List<TraceRecord> workers() {
        return ofType(records(), "worker");
    }

    @Test
    public void theQueueWaitIsTheTimeSinceTheHandOffInWholeMilliseconds() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutorKept", DISCARD, task);
        clock.addAndGet(7 * MS + MS / 2);
        invoke(task, "timed");

        assertEquals(1, workers().size());
        assertEquals(7L, attr(workers().get(0), WAIT));
    }

    @Test
    public void aRebindingHandOffRestartsTheQueueWait() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutorKept", DISCARD, task);
        clock.addAndGet(5 * MS);
        invoke(fx, "viaExecutorKept", DISCARD, task);
        clock.addAndGet(2 * MS);
        invoke(task, "timed");

        assertEquals(2L, attr(workers().get(0), WAIT));
    }

    @Test
    public void withoutOnceEveryResumeMakesASpanAndTheHandOffStays() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutorKept", DISCARD, task);
        invoke(task, "timed");
        invoke(task, "timed");

        assertEquals(2, workers().size());
        assertEquals(1, table.size());
        assertEquals(misses0, count(RESUME_MISSES));
    }

    @Test
    public void onceRemovesTheHandOffSoASecondResumeIsAMiss() throws Exception {
        Runnable task = newTask();
        invoke(fx, "viaExecutorKept", DISCARD, task);
        clock.addAndGet(3 * MS);
        assertEquals(1, table.size());

        invoke(task, "once");
        assertEquals(0, table.size());
        assertEquals(misses0, count(RESUME_MISSES));
        invoke(task, "once");

        assertEquals(Arrays.asList(true, false), begun);
        assertEquals(1, workers().size());
        assertEquals(3L, attr(workers().get(0), WAIT));
        assertEquals(resumes0 + 1, count(RESUMES));
        assertEquals(misses0 + 1, count(RESUME_MISSES));
    }

    @Test
    public void ofTwoThreadsResumingOneKeyExactlyOneBeginsASpan() throws Exception {
        final int rounds = 1000;
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < rounds; i++) {
                final Runnable task = newTask(null, 0);
                invoke(fx, "viaExecutorKept", DISCARD, task);
                final CyclicBarrier start = new CyclicBarrier(2);
                List<Future<?>> runs = new ArrayList<Future<?>>();
                for (int t = 0; t < 2; t++) {
                    runs.add(threads.submit(() -> {
                        start.await(10, TimeUnit.SECONDS);
                        return invoke(task, "once");
                    }));
                }
                for (Future<?> r : runs) {
                    r.get(10, TimeUnit.SECONDS);
                }
                assertEquals("round " + i, i + 1, workers().size());
                assertEquals("round " + i, 0, table.size());
            }
        } finally {
            threads.shutdownNow();
        }
        assertEquals(rounds, Collections.frequency(begun, true));
        assertEquals(rounds, Collections.frequency(begun, false));
        assertEquals(resumes0 + rounds, count(RESUMES));
        assertEquals(misses0 + rounds, count(RESUME_MISSES));
    }

    @Test
    public void aHandOffRacingWithAOneShotResumeIsNotLost() throws Exception {
        final int rounds = 100000;
        final Runnable task = newTask(null, 0);
        final AtomicBoolean stop = new AtomicBoolean();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> resumer = worker.submit(() -> {
                while (!stop.get()) {
                    tracer.resumeContext(task, "worker", WAIT, true);
                    ((LTracer) agentInstance.getTracer()).getLtHandler().realTop().clean();
                }
            });
            invoke(fx, "inline", (Runnable) () -> {
                for (int i = 0; i < rounds; i++) {
                    tracer.handOffContext(task);
                }
            });
            stop.set(true);
            resumer.get(10, TimeUnit.SECONDS);
        } finally {
            stop.set(true);
            worker.shutdownNow();
        }
        assertEquals("every hand-off was stored or rebound (one is of the fixture)",
                handOffs0 + 1 + rounds, count(HAND_OFFS));
    }

    @Test
    public void anAsyncSpanIsNeverRemovedAndGivesNoQueueWait() throws Exception {
        Runnable task = newTask();

        invoke(fx, "viaExecutorAsync", DISCARD, task);
        clock.addAndGet(4 * MS);
        invoke(task, "once");
        assertEquals(1, table.size());
        tracer.asyncSpanEnd(task, null);

        assertEquals(Collections.singletonList(true), begun);
        TraceRecord async = ofType(records(), "async").get(0), child = workers().get(0);
        assertNull(attr(child, WAIT));
        assertEquals(async.getMarker().getDstate().getSpanId(), child.getMarker().getDstate().getParentId());
    }

    @Test
    public void aThreadAlreadyInATraceKeepsTheHandOff() throws Exception {
        final Runnable task = newTask();

        invoke(fx, "inline", (Runnable) () -> {
            tracer.handOffContext(task);
            try {
                invoke(task, "once");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });

        assertEquals(Collections.singletonList(false), begun);
        assertEquals(0, workers().size());
        assertTrue("the hand-off is still there", table.get(task) != null);
        assertEquals(misses0, count(RESUME_MISSES));
    }

    @Test
    public void anUnboundKeyIsAMissAndANullKeyIsIgnored() throws Exception {
        invoke(newTask(), "once");
        assertFalse(tracer.resumeContext(null, "worker", WAIT, true));

        assertEquals(Collections.singletonList(false), begun);
        assertEquals(0, records().size());
        assertEquals(misses0 + 1, count(RESUME_MISSES));
    }

    @Test
    public void withAsyncSpansOffNothingIsResumed() throws Exception {
        Runnable task = newTask();
        invoke(fx, "viaExecutorKept", DISCARD, task);
        ((LTracer) agentInstance.getTracer()).setAsyncEnabled(false);

        invoke(task, "once");

        assertEquals(Collections.singletonList(false), begun);
        assertEquals(0, workers().size());
        assertEquals(1, table.size());
    }
}
