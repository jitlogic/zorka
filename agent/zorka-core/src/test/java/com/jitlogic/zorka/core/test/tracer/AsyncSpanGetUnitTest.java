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

import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** {@code asyncGet} and the duration {@code asyncEnd} gives ({@code ASYNC_DURATION}, {@code asyncSpanEnd}). */
public class AsyncSpanGetUnitTest extends AsyncSpanTestBase {

    private Map<String, Object> rec(Object key) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);
        return rec;
    }

    @Test
    public void asyncEndPutsTheEndedSpansDurationIntoTheRecordOnlyOnceForTwoEnds() throws Exception {
        TraceMarker.setMinTraceTime(0);
        Object key = new Object();
        tracer.asyncSpanBegin("t", key);
        Thread.sleep(5);

        Map<String, Object> first = rec(key), second = rec(key);
        tracer.asyncEnd("KEY", null).process(first);
        tracer.asyncEnd("KEY", null).process(second);

        assertEquals(1, out.size());
        TraceRecord span = out.get(0);
        Object d = first.get(Tracer.ASYNC_DURATION);
        assertTrue("a Long, got " + d, d instanceof Long);
        assertTrue("within 1 ms of " + span.getDuration() + ": " + d, Math.abs((Long) d - span.getDuration()) <= MS);
        assertTrue((Long) d >= 5 * MS);
        assertFalse("the late duplicate end counts nothing", second.containsKey(Tracer.ASYNC_DURATION));
    }

    @Test
    public void asyncSpanEndReturnsTheDurationOrMinusOneWhenItEndedNothing() throws Exception {
        TraceMarker.setMinTraceTime(0);
        Object key = new Object();
        tracer.asyncSpanBegin("t", key);
        Thread.sleep(2);

        long d = tracer.asyncSpanEnd(key, null);

        assertTrue("within 1 ms: " + d, Math.abs(d - out.get(0).getDuration()) <= MS);
        assertEquals(-1L, tracer.asyncSpanEnd(key, null));
        assertEquals(-1L, tracer.asyncSpanEnd(new Object(), null));
        assertEquals(-1L, tracer.asyncSpanEnd(null, null));
    }

    @Test
    public void asyncGetCopiesAnAttributeOfTheOpenSpan() {
        Object key = new Object();
        tracer.asyncSpanBegin("t", key);
        tracer.asyncSpanAttr(key, "rpc.method", "Say");

        Map<String, Object> rec = rec(key);
        tracer.asyncGet("KEY", "rpc.method", "M").process(rec);

        assertEquals("Say", rec.get("M"));
        assertEquals("Say", tracer.asyncSpanGet(key, "rpc.method"));
        assertNull(tracer.asyncSpanGet(key, "no.such.attr"));
    }

    @Test
    public void asyncGetGivesNothingForAnUnknownOrNullKey() {
        Map<String, Object> rec = rec(new Object());
        tracer.asyncGet("KEY", "component", "M").process(rec);
        assertFalse(rec.containsKey("M"));

        Map<String, Object> noKey = new HashMap<String, Object>();
        assertSame(noKey, tracer.asyncGet("KEY", "component", "M").process(noKey));
        assertFalse(noKey.containsKey("M"));
        assertNull(tracer.asyncSpanGet(new Object(), "component"));
        assertNull(tracer.asyncSpanGet(null, "component"));
    }

    @Test
    public void asyncGetAfterTheEndGivesNothing() {
        Object key = new Object();
        tracer.asyncSpanBegin("t", key);
        tracer.asyncSpanEnd(key, null);

        assertNull(tracer.asyncSpanGet(key, "component"));
    }
}
