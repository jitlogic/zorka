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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/** Objects the spring-kafka Probes cannot make sense of: the hooked call behaves exactly as without the agent. */
public class SpringKafkaFaultUnitTest extends SpringKafkaTestBase {

    private Map<String, Object> hostile(String kind) {
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);
        Map<String, Object> r = spring("hostile", "kind", kind);
        assertEquals("no Probe failure for " + kind, errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        assertFalse("outcome slot cleared after " + kind, slotActive());
        return r;
    }

    @Test
    public void aNullRecordIsDeliveredAsWithoutTheAgent() {
        Map<String, Object> r = hostile("nullRecord");

        assertEquals(1, r.get("listenerCalls"));
        assertNull(r.get("thrown"));
    }

    @Test
    public void aRecordWhoseAccessorsThrowIsDeliveredAsWithoutTheAgent() {
        Map<String, Object> r = hostile("hostileRecord");

        assertEquals(1, r.get("listenerCalls"));
        assertNull(r.get("thrown"));
        assertEquals(1, spans("process").size());
    }

    @Test
    public void aRecordWithoutATopicIsDeliveredAsWithoutTheAgent() {
        Map<String, Object> r = hostile("nullTopic");

        assertEquals(1, r.get("listenerCalls"));
        assertNull(r.get("thrown"));
    }

    @Test
    public void aBatchOfNullsAndForeignObjectsIsDeliveredAsWithoutTheAgent() {
        Map<String, Object> r = hostile("mixedBatch");

        assertEquals(1, r.get("listenerCalls"));
        assertNull(r.get("thrown"));
        assertEquals(1, spans("process").size());
    }

    @Test
    public void aBatchWithoutAListOrRecordsIsDeliveredAsWithoutTheAgent() {
        Map<String, Object> r = hostile("nullBatch");

        assertEquals(1, r.get("listenerCalls"));
        assertNull(r.get("thrown"));
    }

    @Test
    public void anExceptionWhoseCauseThrowsStillMarksTheRoot() {
        Map<String, Object> r = hostile("hostileCause");

        assertEquals(1, r.get("listenerCalls"));
        List<TraceRecord> roots = spans("process");
        assertEquals(1, roots.size());
        assertEquals(1, series(FAILED).size());
    }

    @Test
    public void anExceptionWithACyclicCauseChainStillMarksTheRoot() {
        hostile("cyclicCause");

        assertEquals(1, spans("process").size());
        assertEquals(1, series(FAILED).size());
    }

    @Test
    public void theOutcomeSlotIsClearedAfterAFailingDelivery() {
        spring("deliver", "failures", -1, "once", true);

        assertFalse(slotActive());
    }

    @Test
    public void anErrorLeavingTheContainerClearsTheSlotAndCountsTheFailedAttempt() {
        try {
            spring("deliver", "failures", -1, "error", true);
        } catch (AssertionError e) {
            assertEquals("fatal", e.getMessage());
        }

        assertFalse(slotActive());
        TraceRecord root = onlySpan("process");
        assertEquals("java.lang.AssertionError", attr(root, "error.type"));
        assertEquals(Collections.singletonMap("[orders, billing, java.lang.AssertionError]", 1L), series(FAILED));
    }
}
