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
import com.jitlogic.zorka.common.tracedata.TraceMarker;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.ltracer.TraceGroupRules;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static org.junit.Assert.assertEquals;

/** Records of a trace group that the output rejects (full queue) are counted as dropped, not submitted. */
public class AsyncSpanQueueDropUnitTest extends AsyncSpanTestBase {

    private final AtomicBoolean full = new AtomicBoolean(true);

    @Override
    protected ZorkaSubmitter<SymbolicRecord> capture() {
        return new ZorkaSubmitter<SymbolicRecord>() {
            @Override
            public boolean submit(SymbolicRecord obj) {
                return !full.get() && out.add((TraceRecord) obj);
            }
        };
    }

    @Before
    public void resetWarning() {
        TraceGroupRules.resetQueueFullWarning();
        TraceMarker.setMinTraceTime(1000 * MS);
    }

    @Test
    public void ownerAndPendingMemberRejectedAreCountedDropped() throws Exception {
        final Object key = new Object();
        long submitted = count(AgentDiagnostics.TRACES_SUBMITTED);
        long dropped = count(AgentDiagnostics.TRACES_DROPPED);

        invoke(fx, "inSpanKept", null, (Runnable) () -> {
            tracer.asyncSpanBegin("inner", key);
            tracer.asyncSpanEnd(key, null);
        });

        assertEquals(0, out.size());
        assertEquals(submitted, count(AgentDiagnostics.TRACES_SUBMITTED));
        assertEquals("owner and member", dropped + 2, count(AgentDiagnostics.TRACES_DROPPED));
    }

    @Test
    public void memberEndingAfterTheOwnerRejectedIsCountedDropped() throws Exception {
        full.set(false);
        Object key = new Object();
        long submitted = count(AgentDiagnostics.TRACES_SUBMITTED);
        long dropped = count(AgentDiagnostics.TRACES_DROPPED);

        invoke(fx, "inSpanKept", key, null); // owner accepted
        full.set(true);
        onThread("end", key, null);          // the member finds the queue full

        assertEquals(1, out.size());
        assertEquals(submitted + 1, count(AgentDiagnostics.TRACES_SUBMITTED));
        assertEquals(dropped + 1, count(AgentDiagnostics.TRACES_DROPPED));
    }
}
