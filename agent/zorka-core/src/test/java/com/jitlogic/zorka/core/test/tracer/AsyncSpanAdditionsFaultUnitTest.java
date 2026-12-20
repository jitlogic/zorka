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
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.DFK_CLIENT;
import static org.junit.Assert.*;

/** Faults of the application side (carriers, keys) never reach the caller of an Async Span addition. */
public class AsyncSpanAdditionsFaultUnitTest extends AsyncSpanTestBase {

    private static final String TP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    @Before
    public void keepEverySpan() {
        TraceMarker.setMinTraceTime(0);
    }

    private Map<String, Object> rec(Object key, Object carrier) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);
        rec.put("KEY2", new Object());
        rec.put("C", carrier);
        return rec;
    }

    private void allProcessors(Map<String, Object> rec, MapCarrierAccess access) {
        SpyProcessor[] processors = {
                tracer.asyncBeginFrom("t", "KEY", "C", access),
                tracer.asyncInject("KEY", DFK_CLIENT, "C", access),
                tracer.asyncGet("KEY", "component", "M"),
                tracer.asyncDetach("KEY"),
                tracer.asyncRekey("KEY", "KEY2"),
                tracer.asyncEnd("KEY2", null),
        };
        for (SpyProcessor p : processors) {
            assertSame(rec, p.process(rec));
        }
    }

    @Test
    public void anErrorWhoseMessageThrowsEndsTheSpanWithoutThrowingAndGivesItsDuration() {
        Object key = new Object();
        tracer.asyncSpanBegin("t", key);
        Map<String, Object> rec = rec(key, null);
        rec.put("ERR", new IllegalStateException() {
            @Override
            public String getMessage() {
                throw new UnsupportedOperationException("hostile");
            }
        });

        assertSame(rec, tracer.asyncEnd("KEY", "ERR").process(rec));

        assertTrue(rec.get("ASYNC_DURATION") instanceof Long);
        assertNull(tracer.asyncSpanGet(key, "component"));
    }

    @Test
    public void throwingCarrierLeavesTheCallerUnchanged() {
        Map<String, String> carrier = new HashMap<String, String>();
        carrier.put("traceparent", TP);
        Map<String, Object> rec = rec(new Object(), carrier);

        allProcessors(rec, new MapCarrierAccess(true, true));

        assertEquals(1, carrier.size());
        assertEquals("t", rec.get("M"));
        assertEquals(1, out.size());
    }

    @Test
    public void carrierOfAnUnexpectedTypeLeavesTheCallerUnchanged() {
        Map<String, Object> rec = rec(new Object(), "not a map");

        allProcessors(rec, new MapCarrierAccess());
        tracer.asyncSpanBeginFrom("t", new Object(), 42, new MapCarrierAccess());
        tracer.asyncSpanInject(rec.get("KEY2"), DFK_CLIENT, 42, new MapCarrierAccess());

        assertEquals("not a map", rec.get("C"));
        assertEquals(1, out.size());
    }

    @Test
    public void stringAndIntegerKeysWork() {
        for (Object key : new Object[]{new String("key"), Integer.valueOf(123456789)}) {
            out.clear();
            Map<String, Object> rec = rec(key, null);

            allProcessors(rec, new MapCarrierAccess());

            assertEquals(1, out.size());
        }
    }
}
