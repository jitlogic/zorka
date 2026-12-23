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
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** With {@code tracer = no} the hand-off processors and direct calls do nothing. */
public class HandOffTracerOffUnitTest extends ZorkaFixture {

    public HandOffTracerOffUnitTest() {
        configProperties.setProperty("tracer", "no");
    }

    @Test
    public void callsDoNothing() {
        long handOffs = AgentDiagnostics.get(AgentDiagnostics.HAND_OFFS);
        long resumes = AgentDiagnostics.get(AgentDiagnostics.RESUMES);
        long misses = AgentDiagnostics.get(AgentDiagnostics.RESUME_MISSES);
        Object key = new Object();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);

        tracer.handOff("KEY").process(rec);
        tracer.resume("KEY", "t").process(rec);
        tracer.handOffContext(key);
        tracer.resumeContext(key, "t");

        assertEquals(handOffs, AgentDiagnostics.get(AgentDiagnostics.HAND_OFFS));
        assertEquals(resumes, AgentDiagnostics.get(AgentDiagnostics.RESUMES));
        assertEquals(misses, AgentDiagnostics.get(AgentDiagnostics.RESUME_MISSES));
        assertEquals(0, ((LTracer) agentInstance.getTracer()).getAsyncTable().size());
    }

    @Test
    public void resumeWithOptionsDoesNothingAndReturnsFalse() {
        long misses = AgentDiagnostics.get(AgentDiagnostics.RESUME_MISSES);
        Object key = new Object();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);

        tracer.handOffContext(key);
        assertSame(rec, tracer.resume("KEY", "t", "wait", true).process(rec));
        assertFalse(tracer.resumeContext(key, "t", "wait", true));
        assertFalse(tracer.resumeContext(key, "t", null, false));

        assertEquals(misses, AgentDiagnostics.get(AgentDiagnostics.RESUME_MISSES));
    }
}
