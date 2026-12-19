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
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceGroup;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.HandOff;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static com.jitlogic.zorka.common.stats.AgentDiagnostics.*;
import static org.junit.Assert.*;

/** Hand-off entries in the Async Span table: replace, restamping, counter names. */
public class HandOffTableUnitTest {

    private static final long MS = 1000000L;

    private final AtomicLong clock = new AtomicLong(1000 * MS);

    private AsyncTable table(int max, long timeoutMs) {
        return new AsyncTable(max, timeoutMs * MS, new LongSupplier() {
            @Override
            public long getAsLong() {
                return clock.get();
            }
        });
    }

    private static HandOff handOff() {
        return new HandOff(new DTraceContext(1, 2, 0, 3, 0, 0), new TraceGroup());
    }

    @Test
    public void replaceSwapsTheEntryAndRestampsItsCreationTime() {
        AsyncTable t = table(10, 1000);
        Object key = new Object();
        HandOff first = handOff(), second = handOff();
        t.putIfAbsent(key, first);
        long expiredBefore = AgentDiagnostics.get(ASYNC_EXPIRED);

        clock.addAndGet(900 * MS);
        assertTrue(t.replace(key, first, second));
        clock.addAndGet(900 * MS); // 1800 ms after the first put, 900 after the replace

        assertSame(second, t.get(key));
        assertEquals(1000 * MS + 900 * MS, second.getCreated());
        assertEquals(1, t.size());
        assertEquals(expiredBefore, AgentDiagnostics.get(ASYNC_EXPIRED));
    }

    @Test
    public void replaceOfAnotherEntryOrARemovedOneReturnsFalseAndChangesNothing() {
        AsyncTable t = table(10, 1000);
        Object key = new Object();
        HandOff first = handOff(), other = handOff(), second = handOff();
        t.putIfAbsent(key, first);

        assertFalse(t.replace(key, other, second));
        assertSame(first, t.get(key));

        t.remove(key);
        assertFalse(t.replace(key, first, second));
        assertNull(t.get(key));
        assertEquals(0, t.size());
    }

    @Test
    public void handOffHoldsTheContextAndTheGroupOfItsParent() {
        DTraceContext ctx = new DTraceContext(1, 2, 0, 3, 0, 0);
        TraceGroup group = new TraceGroup();
        HandOff h = new HandOff(ctx, group);

        assertSame(ctx, h.getContext());
        assertSame(group, h.getGroup());
    }

    @Test
    public void counterNames() {
        assertEquals("HandOffs", AgentDiagnostics.getName(HAND_OFFS));
        assertEquals("Resumes", AgentDiagnostics.getName(RESUMES));
        assertEquals("ResumeMisses", AgentDiagnostics.getName(RESUME_MISSES));
        assertEquals(44, HAND_OFFS);
        assertEquals(46, RESUME_MISSES);
    }
}
