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

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.tuner.TraceTuningStats;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.test.support.ObjectWalk;
import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import static com.jitlogic.zorka.common.util.ObjectInspector.setField;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.getField;
import static org.junit.Assert.*;

/** The tuner thread collects the stats that trace ends hand over and processes them in batches. */
public class TunerBatchUnitTest {

    private static final long DEADLINE = 10000000000L;

    private static class CountingTuner extends TracerTuner {
        final AtomicInteger passes = new AtomicInteger(), items = new AtomicInteger();

        CountingTuner(Properties props) {
            super(new ZorkaConfig(props), null, null, null);
        }

        @Override
        protected void process(List<TraceTuningStats> batch) {
            super.process(batch);
            passes.incrementAndGet();
            items.addAndGet(batch.size());
        }

        void awaitItems(int n) throws InterruptedException {
            long t0 = System.nanoTime();
            while (items.get() < n && System.nanoTime() - t0 < DEADLINE) Thread.sleep(5);
            assertEquals("stats processed", n, items.get());
        }
    }

    private final Properties props = new Properties();
    private CountingTuner tuner;

    @Before
    public void enableTuning() {
        TraceHandler.setTuningEnabled(true);
    }

    @After
    public void stopTuner() {
        TraceHandler.setTuningEnabled(false);
        if (tuner != null) tuner.stop();
    }

    private LTraceHandler newHandler() {
        return new LTraceHandler(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord item) {
                return true;
            }
        }, new SymbolRegistry(), tuner);
    }

    private static void trace(LTraceHandler h, long tstamp) {
        h.traceEnter(1, tstamp);
        h.traceBegin(1, 1L, 0);
        h.traceEnter(2, tstamp + 1);
        h.traceReturn(tstamp + 2);
        h.traceReturn(tstamp + 3);
    }

    @Test
    public void thousandTraceEndsTakeAFewPasses() throws Exception {
        tuner = new CountingTuner(props);
        tuner.start();
        LTraceHandler h = newHandler();

        for (int i = 0; i < 1000; i++) trace(h, 1000 + 10 * i);

        tuner.awaitItems(1000);
        assertTrue("passes: " + tuner.passes, tuner.passes.get() <= 10);
    }

    @Test
    public void drainReturnsOnceTheHandedOverStatsAreProcessed() throws Exception {
        tuner = new CountingTuner(props);
        tuner.start();
        LTraceHandler h = newHandler();

        for (int i = 0; i < 10; i++) trace(h, 1000 + 10 * i);
        drainQuickly();
        assertEquals("stats processed", 10, tuner.items.get());

        drainQuickly(); // nothing is queued any more
    }

    private void drainQuickly() {
        long t0 = System.nanoTime();
        tuner.drain(2 * DEADLINE / 1000000);
        long took = System.nanoTime() - t0;
        assertTrue("drain took ms: " + took / 1000000, took < DEADLINE);
    }

    /** A tuner with a queue of 16 (wake mark 4) that waits for stats for an hour. */
    private void startPatientTuner() {
        props.setProperty("tracer.tuner.qlen", "16");
        tuner = new CountingTuner(props);
        assertTrue(setField(tuner, "drainInterval", 3600000L));
        tuner.start();
    }

    @Test
    public void aQuarterOfTheQueueEndsTheWait() throws Exception {
        startPatientTuner();
        LTraceHandler h = newHandler();

        for (int round = 1; round <= 3; round++) {
            for (int i = 0; i < 3; i++) trace(h, 1000);
            Thread.sleep(200);
            assertEquals("below the mark", 4 * (round - 1), tuner.items.get());

            trace(h, 1000);
            tuner.awaitItems(4 * round);
        }
    }

    @Test
    public void statsExchangedInsideATraceCountForTheMark() throws Exception {
        startPatientTuner();

        for (int i = 0; i < 4; i++) tuner.exchange(new TraceTuningStats());

        tuner.awaitItems(4);
    }

    @Test
    public void stopEndsTheWaitAndProcessesWhatWasTaken() throws Exception {
        startPatientTuner();
        trace(newHandler(), 1000);
        long t0 = System.nanoTime();
        while (!tuner.getSubmitQueue().isEmpty() && System.nanoTime() - t0 < DEADLINE) Thread.sleep(5);
        Thread thread = getField(tuner, "thread");

        tuner.stop();

        thread.join(10000);
        assertFalse("tuner thread ended", thread.isAlive());
        assertEquals(1, tuner.items.get());
    }

    @Test
    public void virtualThreadParkedAfterItsTraceHoldsNoStats() throws Exception {
        Method start = null;
        try {
            start = Thread.class.getMethod("startVirtualThread", Runnable.class);
        } catch (NoSuchMethodException e) {
            Assume.assumeTrue("no virtual threads on this JDK", false);
        }
        tuner = new CountingTuner(props);
        tuner.start();
        final LTraceHandler h = newHandler();
        final int[] held = {-1};
        final CountDownLatch traced = new CountDownLatch(1);
        final boolean[] done = {false};

        Thread t = (Thread) start.invoke(null, new Runnable() {
            @Override
            public void run() {
                h.traceEnter(1, 1000);
                h.traceBegin(1, 1L, 0);
                h.traceEnter(2, 1001);
                h.traceReturn(1002);
                held[0] = statsHeldBy(h);
                h.traceReturn(1003);
                traced.countDown();
                while (!done[0]) LockSupport.park();
            }
        });
        try {
            assertTrue(traced.await(10, TimeUnit.SECONDS));
            long t0 = System.nanoTime();
            while (t.getState() != Thread.State.WAITING && System.nanoTime() - t0 < DEADLINE) Thread.sleep(5);

            assertEquals("parked", Thread.State.WAITING, t.getState());
            assertEquals("inside the trace", 1, held[0]);
            assertEquals("after the trace", 0, statsHeldBy(h));
        } finally {
            done[0] = true;
            LockSupport.unpark(t);
        }
    }

    private int statsHeldBy(LTraceHandler h) {
        return ObjectWalk.from(h, tuner).instancesOf(TraceTuningStats.class).size();
    }
}
