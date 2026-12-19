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
import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.spy.support.HandOffFixture;
import com.jitlogic.zorka.core.test.spy.support.HandOffRelayTask;
import com.jitlogic.zorka.core.test.spy.support.HandOffTask;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static org.junit.Assert.*;

/**
 * Base of the context hand-off tests that go through real Probes of {@link HandOffFixture} and
 * {@link HandOffTask}: tracer, capturing output (thread-safe, signals waiters), the Probes and helpers. No tests of
 * its own.
 */
public abstract class HandOffTestBase extends ZorkaFixture {

    protected static final long MS = 1000000L;
    protected static final String FIX = HandOffFixture.class.getName();
    protected static final String TASK = HandOffTask.class.getName();
    protected static final String RELAY = HandOffRelayTask.class.getName();

    /** Counters are global: tests assert on deltas taken from here. */
    protected long handOffs0, resumes0, misses0, expired0, dropped0;

    protected final List<TraceRecord> out = new ArrayList<TraceRecord>();
    protected Object fx;
    private long savedMinTraceTime;

    public HandOffTestBase() {
        configProperties.setProperty("tracer", "yes");
        configProperties.setProperty("tracer.distributed", "no");
    }

    protected ZorkaSubmitter<SymbolicRecord> capture() {
        return new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                synchronized (out) {
                    out.add((TraceRecord) obj);
                    out.notifyAll();
                }
                return true;
            }
        };
    }

    @Before
    public void setUpHandOffFixture() throws Exception {
        savedMinTraceTime = TraceMarker.getMinTraceTime();
        TraceMarker.setMinTraceTime(0);

        handOffs0 = count(AgentDiagnostics.HAND_OFFS);
        resumes0 = count(AgentDiagnostics.RESUMES);
        misses0 = count(AgentDiagnostics.RESUME_MISSES);
        expired0 = count(AgentDiagnostics.ASYNC_EXPIRED);
        dropped0 = count(AgentDiagnostics.TRACES_DROPPED);

        tracer.output(capture());
        tracer.include(spy.byMethod(FIX, "*"));
        tracer.include(spy.byMethod(TASK, "*"));
        tracer.include(spy.byMethod(RELAY, "*"));

        handOffProbe("viaExecutor", "TASK", 2, tracer.begin("P"));
        handOffProbe("viaExecutorKept", "TASK", 2, tracer.begin("P", 0));
        handOffProbe("viaExecutorAwait", "TASK", 2, tracer.begin("P", 10000));
        handOffProbe("viaExecutorKeptAwait", "TASK", 2, tracer.begin("P", 0));
        handOffProbe("viaThread", "TASK", 1, tracer.begin("P", 0));
        handOffProbe("viaVirtualThread", "TASK", 1, tracer.begin("P", 0));
        handOffProbe("inline", "TASK", 1, tracer.begin("P", 0));

        spy.add(spy.instance("viaExecutorDirect").onEnter(spy.fetchArg("TASK", 2), tracer.begin("P", 0),
                (SpyProcessor) rec -> {
                    tracer.handOffContext(rec.get("TASK"));
                    return rec;
                }).include(spy.byMethod(FIX, "viaExecutorDirect")));
        spy.add(spy.instance("viaExecutorDropped").onEnter(spy.fetchArg("TASK", 2), tracer.begin("P", 0),
                (SpyProcessor) rec -> {
                    ((LTracer) agentInstance.getTracer()).getLtHandler()
                            .setDTraceState(new DTraceContext(0, 0, 0, 0, 0, 0x200));
                    tracer.handOffContext(rec.get("TASK"));
                    return rec;
                }).include(spy.byMethod(FIX, "viaExecutorDropped")));
        spy.add(spy.instance("viaExecutorAsync").onEnter(spy.fetchArg("TASK", 2), tracer.begin("P", 0),
                tracer.asyncBegin("async", "TASK")).include(spy.byMethod(FIX, "viaExecutorAsync")));

        spy.add(spy.instance("run").onEnter(spy.fetchArg("THIS", 0), tracer.resume("THIS", "worker"))
                .include(spy.byMethod(TASK, "run")));
        spy.add(spy.instance("typed").onEnter(spy.fetchArg("THIS", 0), spy.put("KIND", "pool"),
                tracer.resume("THIS", "worker-${KIND}")).include(spy.byMethod(TASK, "typed")));
        spy.add(spy.instance("direct").onEnter(spy.fetchArg("THIS", 0), (SpyProcessor) rec -> {
            tracer.resumeContext(rec.get("THIS"), "worker");
            return rec;
        }).include(spy.byMethod(TASK, "direct")));

        spy.add(spy.instance("relayRun").onEnter(spy.fetchArg("THIS", 0), tracer.resume("THIS", "relay"))
                .include(spy.byMethod(RELAY, "run")));
        spy.add(spy.instance("relay").onEnter(spy.fetchArg("TASK", 2), tracer.handOff("TASK"))
                .include(spy.byMethod(RELAY, "relay")));

        fx = instantiate(agentInstance.getClassTransformer(), FIX);
    }

    private void handOffProbe(String method, String field, int argIndex, SpyProcessor begin) {
        spy.add(spy.instance(method).onEnter(spy.fetchArg(field, argIndex), begin, tracer.handOff(field))
                .include(spy.byMethod(FIX, method)));
    }

    @After
    public void tearDownHandOffFixture() {
        TraceMarker.setMinTraceTime(savedMinTraceTime);
    }

    /** A task with its own class loader (so its Probes are on), sleeping {@code sleepMs} in {@code nested()}. */
    protected Runnable newTask(CountDownLatch gate, long sleepMs) throws Exception {
        return (Runnable) instantiate(agentInstance.getClassTransformer(), TASK, gate, sleepMs);
    }

    /** A task (Trace Type "relay" when resumed) whose resumed {@code run()} hands {@code next} off to {@code executor}. */
    protected Runnable newRelay(Executor executor, Runnable next) throws Exception {
        return (Runnable) instantiate(agentInstance.getClassTransformer(), RELAY, executor, next);
    }

    protected Runnable newTask() throws Exception {
        return newTask(null, 2);
    }

    /** Waits (10 s at most) until the output holds at least {@code n} records; returns a copy of them. */
    protected List<TraceRecord> awaitRecords(int n) throws InterruptedException {
        long deadline = System.nanoTime() + 10000 * MS;
        synchronized (out) {
            while (out.size() < n && System.nanoTime() < deadline) {
                out.wait(50);
            }
            return new ArrayList<TraceRecord>(out);
        }
    }

    protected List<TraceRecord> records() {
        synchronized (out) {
            return new ArrayList<TraceRecord>(out);
        }
    }

    /** The records of a Trace Type, in output order (the child may be emitted before its parent). */
    protected List<TraceRecord> ofType(List<TraceRecord> recs, String traceType) {
        List<TraceRecord> ret = new ArrayList<TraceRecord>();
        for (TraceRecord r : recs) {
            if (traceType.equals(name(r.getTraceId()))) {
                ret.add(r);
            }
        }
        return ret;
    }

    protected String name(int symbol) {
        return symbols.symbolName(symbol);
    }

    protected static long count(int counter) {
        return AgentDiagnostics.get(counter);
    }

    /** One worker thread; remembers the Runnable that {@code beforeExecute} received, releases {@code done} after it ran. */
    protected static class RecordingPool extends ThreadPoolExecutor {

        public volatile Runnable received;
        public final Semaphore done = new Semaphore(0);

        /** Counted down after each task (after its child record was submitted). */
        public volatile CountDownLatch afterLatch;

        public RecordingPool() {
            super(1, 1, 1, TimeUnit.MINUTES, new LinkedBlockingQueue<Runnable>());
        }

        @Override
        protected void beforeExecute(Thread t, Runnable r) {
            received = r;
        }

        @Override
        protected void afterExecute(Runnable r, Throwable t) {
            done.release();
            CountDownLatch latch = afterLatch;
            if (latch != null) {
                latch.countDown();
            }
        }

        /** Waits (10 s at most) for one more task to finish. */
        public void awaitTask() throws InterruptedException {
            assertTrue("task did not finish", done.tryAcquire(10, TimeUnit.SECONDS));
        }
    }

    /** An executor that drops the task: the test runs it itself later. */
    protected static final Executor DISCARD = new Executor() {
        @Override
        public void execute(Runnable command) {
        }
    };
}
