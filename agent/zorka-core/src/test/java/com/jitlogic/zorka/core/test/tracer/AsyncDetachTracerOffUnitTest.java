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
import com.jitlogic.zorka.core.test.spy.support.AsyncDetachFixture;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.*;

/** With {@code tracer = no} detach stores nothing. */
public class AsyncDetachTracerOffUnitTest extends ZorkaFixture {

    public AsyncDetachTracerOffUnitTest() {
        configProperties.setProperty("tracer", "no");
    }

    @Test
    public void detachStoresNothing() throws Exception {
        String fix = AsyncDetachFixture.class.getName();
        spy.add(spy.instance("serve").onEnter(spy.fetchArg("KEY", 1), tracer.begin("P", 0))
                .onReturn(tracer.asyncDetach("KEY")).include(spy.byMethod(fix, "serve")));
        Object fx = instantiate(agentInstance.getClassTransformer(), fix);
        long begun = AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN);
        Object key = new Object();

        invoke(fx, "serve", key, 1L);
        tracer.asyncSpanDetach(key);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("KEY", key);
        assertSame(rec, tracer.asyncDetach("KEY").process(rec));

        assertEquals(begun, AgentDiagnostics.get(AgentDiagnostics.ASYNC_BEGUN));
        assertEquals(0, ((LTracer) agentInstance.getTracer()).getAsyncTable().size());
        assertEquals(-1L, tracer.asyncSpanEnd(key, null));
    }
}
