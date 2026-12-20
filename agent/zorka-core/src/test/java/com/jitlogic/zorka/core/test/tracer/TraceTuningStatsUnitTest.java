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
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.TraceHandler;
import com.jitlogic.zorka.core.spy.tuner.TraceTuningStats;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import org.junit.After;
import org.junit.Test;

import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.*;

public class TraceTuningStatsUnitTest {

    @After
    public void restoreTuningDefault() {
        TraceHandler.setTuningEnabled(false);
    }

    @Test
    public void newStatsHaveSixtyFourSlots() {
        assertEquals(64, new TraceTuningStats().getSize());
    }

    @Test
    public void thousandMidsGrowTheTableAndKeepEveryRank() {
        Set<Integer> mids = new LinkedHashSet<Integer>();
        Random rnd = new Random(42);
        while (mids.size() < 1000) {
            mids.add(1 + rnd.nextInt(1000000));
        }

        TraceTuningStats s = new TraceTuningStats();
        int i = 0;
        for (int mid : mids) {
            s.markRank(mid, 1 + (i++ % 5));
        }

        int size = s.getSize();
        assertTrue("size " + size + " in [1024,2048]", size >= 1024 && size <= 2048);
        assertEquals("size is a power of two", 0, size & (size - 1));

        i = 0;
        for (int mid : mids) {
            assertEquals("rank of mid " + mid, 1 + (i++ % 5), s.getRank(mid));
        }
    }

    /** Fills a table to its maximum size: sequential mids 1..2048 each sit in slot {@code mid & 2047}. */
    private static TraceTuningStats fullTable(int rank) {
        TraceTuningStats s = new TraceTuningStats();
        for (int mid = 1; mid <= TraceTuningStats.STATS_SIZE; mid++) {
            assertTrue(s.markRank(mid, rank));
        }
        assertEquals(TraceTuningStats.STATS_SIZE, s.getSize());
        assertEquals(0, s.getMisses0());
        return s;
    }

    @Test
    public void replacementAtMaximumSizeStoresTheMid() {
        TraceTuningStats s = fullTable(1);

        // Same slot as mid 5; its probe window holds only foreign mids of rank 1 (< XCL_MIN1): first pass replaces.
        assertTrue(s.markRank(TraceTuningStats.STATS_SIZE + 5, 3));

        assertEquals(4, s.getRank(TraceTuningStats.STATS_SIZE + 5));
        assertEquals(0, s.getRank(5));
        assertEquals(1, s.getMisses0());
        assertEquals(0, s.getMisses1());
    }

    @Test
    public void secondReplacementPassStoresTheMid() {
        TraceTuningStats s = fullTable(10);

        // Rank 10 is not below XCL_MIN1 but below XCL_MIN2: the second pass replaces.
        assertTrue(s.markRank(TraceTuningStats.STATS_SIZE + 5, 3));

        assertEquals(13, s.getRank(TraceTuningStats.STATS_SIZE + 5));
        assertEquals(0, s.getRank(5));
        assertEquals(1, s.getMisses0());
        assertEquals(1, s.getMisses1());
        assertEquals(0, s.getMisses2());
    }

    @Test
    public void tenThousandMidsReachMaximumSizeAndMiss() {
        TraceTuningStats s = new TraceTuningStats();
        for (int mid = 1; mid <= 10000; mid++) {
            s.markRank(mid, 1 + (mid % 30));
        }

        assertEquals(TraceTuningStats.STATS_SIZE, s.getSize());
        // Replacements now keep the new mid in the slot. Before the fix they emptied it (stored 0), so later mids
        // found free slots and missed less (4191/3449/0). misses2 is now non-zero: once it reaches MMAX, markRank
        // returns false and TraceHandler starts a tuning exchange earlier (the designed behaviour the bug hid).
        assertEquals(7952, s.getMisses0());
        assertEquals(7608, s.getMisses1());
        assertEquals(5359, s.getMisses2());
    }

    @Test
    public void clearKeepsTheGrownSize() {
        TraceTuningStats s = new TraceTuningStats();
        for (int mid = 1; mid <= 200; mid++) {
            s.markRank(mid, 1);
        }
        int size = s.getSize();
        assertTrue(size > 64);

        s.clear();

        assertEquals(size, s.getSize());
        assertEquals(0, s.getRank(1));
    }

    /** Fills a table to its maximum size with high ranks, then misses until the full-miss counter reaches MMAX. */
    private static void driveToFullMisses(TraceTuningStats s) {
        for (int mid = 10000; mid < 10000 + TraceTuningStats.STATS_SIZE; mid++) {
            assertTrue(s.markRank(mid, 100));
        }
        assertEquals(TraceTuningStats.STATS_SIZE, s.getSize());
        assertEquals(0, s.getMisses0());

        boolean last = true;
        for (int i = 0; i < 20; i++) {
            last = s.markRank(20000 + i, 1);
        }
        assertTrue(s.getMisses0() > 0);
        assertTrue(s.getMisses1() > 0);
        assertTrue(s.getMisses2() >= TraceTuningStats.MMAX);
        assertFalse(last);
    }

    @Test
    public void clearResetsMissCounters() {
        TraceTuningStats s = new TraceTuningStats();
        driveToFullMisses(s);

        s.clear();

        assertEquals(0, s.getMisses0());
        assertEquals(0, s.getMisses1());
        assertEquals(0, s.getMisses2());
        assertEquals(TraceTuningStats.STATS_SIZE, s.getSize());
    }

    /**
     * Number of {@code TracerTuner.submit} calls (tuning exchanges) caused by one miss at full size of {@code s}
     * after it went through the tuner's own recycle path ({@code release}, which clears it).
     */
    private int submissionsOnOneMiss(TraceTuningStats s) {
        Properties props = new Properties();
        props.setProperty("tracer.tuner.qlen", "0");
        final int[] submits = {0};
        TracerTuner tuner = new TracerTuner(new ZorkaConfig(props), null, null, null) {
            @Override
            public boolean submit(TraceTuningStats stats) {
                submits[0]++;
                return super.submit(stats);
            }
        };

        tuner.release(s);

        for (int mid = 10000; mid < 10000 + TraceTuningStats.STATS_SIZE; mid++) {
            s.markRank(mid, 100);
        }
        assertEquals(TraceTuningStats.STATS_SIZE, s.getSize());

        TraceHandler.setTuningEnabled(true);
        LTraceHandler h = new LTraceHandler(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord item) {
                return true;
            }
        }, new SymbolRegistry(), tuner);
        h.traceEnter(30000, 1000);
        h.traceReturn(1001);

        return submits[0];
    }

    @Test
    public void recycledFullStatsDoNotForceAnExchangeOnAMiss() {
        assertEquals(0, submissionsOnOneMiss(new TraceTuningStats()));

        TraceTuningStats recycled = new TraceTuningStats();
        driveToFullMisses(recycled);
        assertEquals(0, submissionsOnOneMiss(recycled));
    }

    @Test
    public void releaseWithFullQueueReturnsAtOnceAndCountsDrop() {
        Properties props = new Properties();
        props.setProperty("tracer.tuner.qlen", "1");
        // Not started: nothing drains the queue.
        TracerTuner tuner = new TracerTuner(new ZorkaConfig(props), null, null, null);
        tuner.release(new TraceTuningStats());

        long drops0 = AgentDiagnostics.get(AgentDiagnostics.TUNER_DROPS);
        long fastest = Long.MAX_VALUE;
        for (int i = 0; i < 10; i++) {
            TraceTuningStats s = new TraceTuningStats();
            long t0 = System.nanoTime();
            tuner.release(s);
            fastest = Math.min(fastest, System.nanoTime() - t0);
        }

        assertTrue("fastest release took " + fastest + "ns", fastest < 1000000L);
        assertEquals(10, AgentDiagnostics.get(AgentDiagnostics.TUNER_DROPS) - drops0);
    }

    @Test
    public void exchangeWithFullQueueCountsDrop() {
        Properties props = new Properties();
        props.setProperty("tracer.tuner.qlen", "1");
        // Not started: nothing drains the queue.
        TracerTuner tuner = new TracerTuner(new ZorkaConfig(props), null, null, null);
        tuner.release(new TraceTuningStats());

        long drops0 = AgentDiagnostics.get(AgentDiagnostics.TUNER_DROPS);
        // The submit timeout (1 ms) passes, the stats are dropped and counted.
        TraceTuningStats s = tuner.exchange(new TraceTuningStats());

        assertNotNull(s);
        assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.TUNER_DROPS) - drops0);
    }

    @Test
    public void exchangeWithRoomCountsNoDrop() {
        Properties props = new Properties();
        props.setProperty("tracer.tuner.qlen", "2");
        // Not started: the queue has room, so submits succeed.
        TracerTuner tuner = new TracerTuner(new ZorkaConfig(props), null, null, null);

        long drops0 = AgentDiagnostics.get(AgentDiagnostics.TUNER_DROPS);
        assertNotNull(tuner.exchange(new TraceTuningStats()));
        assertNotNull(tuner.exchange(null));

        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.TUNER_DROPS) - drops0);
    }
}
