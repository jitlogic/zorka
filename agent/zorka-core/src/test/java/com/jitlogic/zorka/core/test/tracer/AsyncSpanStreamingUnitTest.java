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
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.stracer.STracer;
import com.jitlogic.zorka.core.test.spy.support.MapCarrierAccess;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** With the streaming tracer the Async Span processors and their additions run without exception and emit nothing. */
public class AsyncSpanStreamingUnitTest extends ZorkaFixture {

    public AsyncSpanStreamingUnitTest() {
        configProperties.setProperty("tracer", "yes");
        configProperties.setProperty("tracer.type", "streaming");
    }

    @Test
    public void processorsDoNothing() {
        final AtomicInteger submitted = new AtomicInteger();
        tracer.output(new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                submitted.incrementAndGet();
                return true;
            }
        });
        assertTrue(agentInstance.getTracer() instanceof STracer);
        long begun = AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN);
        long ended = AgentDiagnostics.get(AgentDiagnostics.ASYNC_ENDED);
        Object key = new Object();

        for (int i = 0; i < 2; i++) { // the second round: the warning is logged once only
            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("KEY", key);
            rec.put("V", "v");
            rec.put("ERR", new RuntimeException("x"));
            tracer.asyncBegin("t", "KEY").process(rec);
            tracer.asyncAttr("KEY", "a", "V").process(rec);
            tracer.asyncEnd("KEY", "ERR").process(rec);
            tracer.asyncSpanBegin("t", key);
            tracer.asyncBeginIn("t", "KEY", "V").process(rec);
            tracer.asyncSpanBeginIn("t", key, rec);
            tracer.asyncSpanAttr(key, "a", "v");
            tracer.asyncSpanEnd(key, null);

            Map<String, String> carrier = new HashMap<String, String>();
            rec.put("C", carrier);
            rec.put("KEY2", new Object());
            tracer.asyncBeginFrom("t", "KEY", "C", new MapCarrierAccess()).process(rec);
            tracer.asyncInject("KEY", TracerLib.DFK_CLIENT, "C", new MapCarrierAccess()).process(rec);
            tracer.asyncGet("KEY", "component", "M").process(rec);
            tracer.asyncRekey("KEY", "KEY2").process(rec);
            tracer.asyncDetach("KEY").process(rec);
            tracer.asyncSpanBeginFrom("t", key, carrier, new MapCarrierAccess());
            tracer.asyncSpanInject(key, TracerLib.DFK_CLIENT, carrier, new MapCarrierAccess());
            assertNull(tracer.asyncSpanGet(key, "component"));
            tracer.asyncSpanRekey(key, rec.get("KEY2"));
            tracer.asyncSpanTimeout(key, 1000);
            tracer.asyncSpanDetach(key);
            assertEquals(-1L, tracer.asyncSpanEnd(key, null));
            assertTrue(carrier.isEmpty());
            assertFalse(rec.containsKey("M"));
        }

        assertEquals(0, submitted.get());
        assertEquals(begun, AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals(ended, AgentDiagnostics.get(AgentDiagnostics.ASYNC_ENDED));
    }
}
