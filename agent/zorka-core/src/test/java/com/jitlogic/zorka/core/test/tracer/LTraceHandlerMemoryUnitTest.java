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
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.tuner.TraceTuningStats;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.ZorkaLoggerFactory;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.getField;
import static org.junit.Assert.*;

/**
 * Per-thread tuner state of the Local Tracer's handler: small while a trace runs, handed back when it ends.
 */
public class LTraceHandlerMemoryUnitTest extends ZorkaFixture {

    private LTraceHandler h;
    private TracerTuner tuner;
    private int[] mids = new int[30];
    private int traceId;
    private long clock = 1000;

    public LTraceHandlerMemoryUnitTest() {
        configProperties.setProperty("tracer.tuner", "yes");
        configProperties.setProperty("tracer.tuner.qlen", "0");
        configProperties.setProperty("tracer.type", "local");
    }

    @Before
    public void setUpHandler() {
        tuner = agentInstance.getTracerTuner();
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord item) {
                return true;
            }
        });
        h = (LTraceHandler) agentInstance.getTracer().getHandler();
        for (int i = 0; i < mids.length; i++) {
            mids[i] = symbols.methodId("some.Class" + i, "method" + i, "()V");
        }
        traceId = symbols.symbolId("HTTP");
        TraceHandler.setTuningEnabled(true);
        TraceHandler.setTuningDefaultExchInterval(1000000000000000L);
    }

    @After
    public void restoreExchangeInterval() {
        TraceHandler.setTuningDefaultExchInterval(TraceHandler.TUNING_DEFAULT_EXCH_INTERVAL);
    }

    /** Enters a trace 20 frames deep and calls 30 distinct methods at its bottom; returns the number of calls. */
    private int enterDeepTrace() {
        h.traceEnter(mids[0], clock++);
        h.traceBegin(traceId, 1L, 0);
        for (int d = 1; d < 20; d++) {
            h.traceEnter(mids[d], clock++);
        }
        for (int mid : mids) {
            h.traceEnter(mid, clock++);
            h.traceReturn(clock++);
        }
        return 20 + mids.length;
    }

    private void unwind(int depth) {
        for (int d = 0; d < depth; d++) {
            h.traceReturn(clock++);
        }
    }

    private long tunerCalls() throws Exception {
        return (Long) getField(tuner, "calls");
    }

    @Test
    public void statsStaySmallInsideADeepTrace() throws Exception {
        enterDeepTrace();

        TraceTuningStats stats = getField(h, "tunStats");
        assertNotNull(stats);
        assertTrue("stats size " + stats.getSize(), stats.getSize() <= 128);
    }

    @Test
    public void traceEndHandsStatsBackAndLeavesAnEmptyRoot() throws Exception {
        int calls = enterDeepTrace();
        unwind(20);

        assertNull("handler holds no stats", getField(h, "tunStats"));
        assertEquals(calls, tunerCalls());

        TraceRecord top = h.realTop();
        assertNull(top.getParent());
        assertEquals(0, top.numChildren());
        assertEquals(0, top.numAttrs());
        assertNull(top.getMarker());
        assertNull(top.getException());
        assertTrue(top.isEmpty());
    }

    @Test
    public void traceEndingWithErrorHandsStatsBack() throws Exception {
        int calls = enterDeepTrace();
        unwind(19);
        h.traceError(new RuntimeException("boom"), clock++);

        assertNull("handler holds no stats", getField(h, "tunStats"));
        assertEquals(calls, tunerCalls());
    }

    @Test
    public void untracedCallsKeepTheirStats() throws Exception {
        h.traceEnter(mids[0], clock++);
        h.traceReturn(clock++);
        TraceTuningStats stats = getField(h, "tunStats");
        long calls0 = tunerCalls();

        for (int i = 0; i < 1000; i++) {
            h.traceEnter(mids[i % mids.length], clock++);
            h.traceReturn(clock++);
        }

        assertSame(stats, getField(h, "tunStats"));
        assertEquals(calls0, tunerCalls());
    }

    /** Every new (virtual) thread makes a handler: threads must not queue for a lock of the whole agent there. */
    @Test
    public void newHandlerNeedsNoLockOfTheLoggerFactory() throws Exception {
        final LTraceHandler[] made = new LTraceHandler[1];
        Thread t = new Thread() {
            @Override
            public void run() {
                made[0] = new LTraceHandler(null, symbols, tuner);
            }
        };
        synchronized (ZorkaLoggerFactory.getInstance()) {
            t.start();
            t.join(5000);
            assertNotNull("handler made while the lock is held", made[0]);
        }
    }
}
