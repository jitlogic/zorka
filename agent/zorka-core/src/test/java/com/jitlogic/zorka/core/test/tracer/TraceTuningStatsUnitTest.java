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
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.spy.tuner.TraceTuningStats;
import com.jitlogic.zorka.core.spy.tuner.TracerTuner;
import org.junit.Test;

import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.*;

public class TraceTuningStatsUnitTest {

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

    @Test
    public void tenThousandMidsReachMaximumSizeAndMissAsBefore() {
        TraceTuningStats s = new TraceTuningStats();
        for (int mid = 1; mid <= 10000; mid++) {
            s.markRank(mid, 1 + (mid % 30));
        }

        assertEquals(TraceTuningStats.STATS_SIZE, s.getSize());
        // Recorded on the fixed-size (2048 slots) table before it started growing.
        assertEquals(4191, s.getMisses0());
        assertEquals(3449, s.getMisses1());
        assertEquals(0, s.getMisses2());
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
}
