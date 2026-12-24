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
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.spy.TracerLib.DFK_CLIENT;
import static org.junit.Assert.*;

/** With {@code tracer = no} every Async Span addition is a no-op. */
public class AsyncSpanAdditionsOffUnitTest extends ZorkaFixture {

    public AsyncSpanAdditionsOffUnitTest() {
        configProperties.setProperty("tracer", "no");
    }

    @Test
    public void processorsAndDirectFormsStoreNothingAndLeaveTheRecordAndCarrierUnchanged() {
        long begun = AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN);
        Object key = new Object(), key2 = new Object();
        Map<String, String> carrier = new HashMap<String, String>();
        carrier.put("traceparent", "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01");
        Map<String, String> empty = new HashMap<String, String>();
        MapCarrierAccess access = new MapCarrierAccess();

        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);
        rec.put("KEY2", key2);
        rec.put("C", carrier);
        rec.put("E", empty);
        Map<String, Object> before = new HashMap<String, Object>(rec);

        SpyProcessor[] processors = {
                tracer.asyncBeginIn("t", "KEY", "KEY2"),
                tracer.asyncBeginFrom("t", "KEY", "C", access),
                tracer.asyncInject("KEY", DFK_CLIENT, "E", access),
                tracer.asyncGet("KEY", "component", "M"),
                tracer.asyncRekey("KEY", "KEY2"),
                tracer.asyncDetach("KEY"),
                tracer.asyncEnd("KEY", null),
        };
        for (SpyProcessor p : processors) {
            assertSame(rec, p.process(rec));
        }
        tracer.asyncSpanBeginFrom("t", key, carrier, access);
        tracer.asyncSpanBeginIn("t", key, key2);
        tracer.asyncSpanInject(key, DFK_CLIENT, empty, access);
        assertNull(tracer.asyncSpanGet(key, "component"));
        tracer.asyncSpanRekey(key, key2);
        tracer.asyncSpanTimeout(key, 1000);
        tracer.asyncSpanDetach(key);
        assertEquals(-1L, tracer.asyncSpanEnd(key, null));

        assertEquals(before, rec);
        assertTrue(empty.isEmpty());
        assertEquals(begun, AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals(0, ((LTracer) agentInstance.getTracer()).getAsyncTable().size());
    }
}
