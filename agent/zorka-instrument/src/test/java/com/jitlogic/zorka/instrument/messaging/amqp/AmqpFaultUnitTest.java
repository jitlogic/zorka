package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/**
 * Hostile client objects leave the calls unchanged and the Spans whole (AC 6). The fault-injection kit
 * ({@code FaultInjectionUnitTest}) covers every processor with nulls, wrong types and hostile objects.
 */
public class AmqpFaultUnitTest extends AmqpTestBase {

    @Test
    public void throwingGettersOfMessageSenderTrackerAndDeliveryLeaveTheCallsUnchanged() {
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = run("hostile");

        assertEquals("ClientTracker", r.get("tracker"));
        assertEquals(Boolean.TRUE, r.get("remoteSettled"));
        assertEquals("delivery already settled", r.get("listenerError"));
        TraceRecord publish = spans("send").get(0);
        assertNull("no destination from a failing address()", attr(publish, "messaging.destination.name"));
        assertNull(attr(publish, "messaging.destination.anonymous"));
        TraceRecord settle = only("settle");
        assertEquals("settled", attr(settle, "messaging.amqp.disposition"));
        assertFalse(isError(settle));
        TraceRecord root = only("process");
        assertNull(attr(root, "messaging.amqp.disposition"));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
