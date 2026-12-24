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
import com.jitlogic.zorka.core.test.support.ObjectWalk;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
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

    /** A parked request that has called up to 56 methods holds the smallest table, also when their mids pile up. */
    @Test
    public void smallestTableGrowsOnlyWhenNearlyFull() {
        TraceTuningStats s = new TraceTuningStats();
        for (int i = 0; i < 64; i++) {
            assertTrue(s.markRank(640 + 65 * (i / 8) + i % 8, 1 + i % 5)); // runs of neighbours that pile up
            if (i < 56) assertEquals("after " + (i + 1) + " mids", 64, s.getSize());
        }
        for (int i = 0; i < 64; i++) {
            assertEquals(1 + i % 5, s.getRank(640 + 65 * (i / 8) + i % 8));
        }
        assertEquals(0, s.getRank(1));

        assertTrue(s.markRank(1, 7));
        assertTrue("grown to " + s.getSize(), s.getSize() > 64);
        assertEquals(7, s.getRank(1));
        assertEquals(1, s.getRank(640));
    }

    /** Every parked request holds stats: a small table with small ranks takes an int per slot. */
    @Test
    public void smallRanksTakeFourBytesPerSlot() {
        TraceTuningStats s = new TraceTuningStats();
        for (int mid = 1; mid <= 64; mid++) {
            assertTrue(s.markRank(mid * 1000, 4000));
        }
        assertEquals("long[] tables", 0, ObjectWalk.from(s).instancesOf(long[].class).size());
        assertEquals(4000, s.getRank(1000));
        s.markRank(1000, -4000);
        assertEquals(0, s.getRank(1000));
        assertEquals(4000, s.getRank(64000));
    }

    @Test
    public void rankOrMidTooLargeForASmallSlotKeepsAllRanks() {
        int[][] marks = { {7, 5000}, {0xFFFFF, 1}, {0x100000, 3}, {Integer.MAX_VALUE, 2} };
        for (int[] mark : marks) {
            TraceTuningStats s = new TraceTuningStats();
            for (int mid = 1; mid <= 40; mid++) s.markRank(mid * 3, mid);

            assertTrue(s.markRank(mark[0], mark[1]));

            assertEquals("mid " + mark[0], mark[1], s.getRank(mark[0]));
            assertEquals(64, s.getSize());
            Set<Long> entries = new LinkedHashSet<Long>();
            for (int i = 0; i < s.getSize(); i++) entries.add(s.getEntry(i));
            for (int mid = 1; mid <= 40; mid++) {
                assertEquals(mid, s.getRank(mid * 3));
                assertTrue(entries.contains((long) mid << 32 | mid * 3));
            }
            assertTrue(entries.contains((long) mark[1] << 32 | mark[0]));
        }
    }

    @Test
    public void rankSumsPastTheSmallSlotLimit() {
        TraceTuningStats s = new TraceTuningStats();
        for (int i = 0; i < 10000; i++) s.markRank(5, 1);
        assertEquals(10000, s.getRank(5));
    }

    /**
     * Ranks equal the plain sums per mid, for random marks: mids near each other or far apart, some above the small
     * slot's limit, some rank sums above it, penalties (also for mids without a slot), up to twice the initial size.
     */
    @Test
    public void ranksAreTheSumsOfTheMarks() {
        Random rnd = new Random(1);
        int[] midLimits = {200, 200000, 3000000};
        for (int run = 0; run < 3000; run++) {
            TraceTuningStats s = new TraceTuningStats();
            Map<Integer, Long> sums = new HashMap<Integer, Long>();
            int[] mids = new int[1 + rnd.nextInt(run % 2 == 0 ? 64 : 128)];
            for (int i = 0; i < mids.length; i++) mids[i] = 1 + rnd.nextInt(midLimits[run % 3]);

            for (int k = 0; k < 400; k++) {
                int mid = mids[rnd.nextInt(mids.length)];
                long sum = sums.containsKey(mid) ? sums.get(mid) : 0;
                int delta = rnd.nextInt(200) == 0 ? 5000 : 1 + rnd.nextInt(5);
                if (rnd.nextInt(4) == 0 && (sum == 0 || sum > delta)) {
                    delta = -delta; // never down to 0: that frees the slot and may cut off mids behind it
                }
                assertTrue(s.markRank(mid, delta));
                sums.put(mid, Math.max(0, sum + delta));
            }

            for (int mid : mids) {
                long expected = sums.containsKey(mid) ? sums.get(mid) : 0;
                assertEquals("run " + run + " mid " + mid, expected, s.getRank(mid));
            }
        }
    }

    /** Mid 0 marks a free slot: a rank stored under it would pass to the next mid that takes the slot. */
    @Test
    public void midZeroNeverHoldsARank() {
        TraceTuningStats small = new TraceTuningStats();
        assertMidZeroIgnored(small, 64);

        TraceTuningStats grown = new TraceTuningStats();
        for (int mid = 1; mid <= 100; mid++) grown.markRank(mid, 1);
        assertTrue(grown.getSize() > 64);
        assertMidZeroIgnored(grown, grown.getSize());
    }

    /** @param other a mid without a rank that probes the same slot as mid 0 first */
    private static void assertMidZeroIgnored(TraceTuningStats s, int other) {
        assertTrue(s.markRank(0, 1000000));

        for (int slot = 0; slot < s.getSize(); slot++) {
            long entry = s.getEntry(slot);
            if ((entry & TraceTuningStats.MID_MASK) == 0) assertEquals("slot " + slot, 0L, entry);
        }

        s.markRank(other, 1);
        assertEquals(1, s.getRank(other));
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

    /** The ranks met through {@code nextUsed}, by slot. */
    private static Map<Integer, Long> usedEntries(TraceTuningStats s) {
        Map<Integer, Long> found = new HashMap<Integer, Long>();
        int last = -1;
        for (int slot = s.nextUsed(0); slot != -1; slot = s.nextUsed(slot + 1)) {
            assertTrue("slot " + slot + " after " + last, slot > last && slot < s.getSize());
            if (s.getEntry(slot) != 0) found.put(slot, s.getEntry(slot));
            last = slot;
        }
        return found;
    }

    private static Map<Integer, Long> allEntries(TraceTuningStats s) {
        Map<Integer, Long> found = new HashMap<Integer, Long>();
        for (int slot = 0; slot < s.getSize(); slot++) {
            if (s.getEntry(slot) != 0) found.put(slot, s.getEntry(slot));
        }
        return found;
    }

    /** Random marks: small and large ranks and mids, penalties that free slots, growth, replacement at full size. */
    @Test
    public void usedSlotsAreThoseOfAFullScan() {
        Random rnd = new Random(7);
        int[] marks = {5, 60, 300, 3000, 12000};
        for (int run = 0; run < 300; run++) {
            TraceTuningStats s = new TraceTuningStats();
            for (int pass = 0; pass < 3; pass++) { // recycled twice
                int limit = 1 + rnd.nextInt(run % 3 == 0 ? 5000000 : 6000);
                for (int k = marks[(run + pass) % marks.length]; k > 0; k--) {
                    int delta = rnd.nextInt(4) == 0 ? -1 - rnd.nextInt(50) : 1 + rnd.nextInt(rnd.nextInt(50) == 0 ? 9000 : 9);
                    s.markRank(1 + rnd.nextInt(limit), delta);
                }

                assertEquals("run " + run + " pass " + pass, allEntries(s), usedEntries(s));

                s.clear();
                assertEquals(-1, s.nextUsed(0));
                assertEquals("cleared", 0, allEntries(s).size());
            }
        }
    }

    @Test
    public void aFewMarksInAGrownTableUseAFewSlots() {
        TraceTuningStats s = fullTable(10);
        s.clear();

        for (int mid = 100; mid < 600; mid += 100) s.markRank(mid, 2);

        int slots = 0;
        for (int slot = s.nextUsed(0); slot != -1; slot = s.nextUsed(slot + 1)) slots++;
        assertEquals(TraceTuningStats.STATS_SIZE, s.getSize());
        assertEquals(5, slots);
        assertEquals(5, usedEntries(s).size());
        for (int mid = 100; mid < 600; mid += 100) assertEquals(2, s.getRank(mid));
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
