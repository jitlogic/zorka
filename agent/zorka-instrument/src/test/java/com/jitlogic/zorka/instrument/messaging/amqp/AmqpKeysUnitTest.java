package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code amqp.instrument = no} and {@code tracer = no}: no Probe, no Span, no messaging metric (AC 6). */
public class AmqpKeysUnitTest extends AmqpTestBase {

    private boolean tracer = true;

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().tracer(tracer).prop("amqp.instrument", tracer ? "no" : "yes");
    }

    private void callsLeaveNoTrace() {
        run("publish", opts("remote", "ACCEPTED"));
        run("consume", opts("listener", "message"));
        for (String sdef : f.sdefs().keySet()) {
            assertTrue(sdef, !sdef.startsWith("PROTONJ2_") && !sdef.startsWith("SPRING_AMQP_"));
        }
        assertEquals(describe(out), 0, spans("send").size() + spans("settle").size() + spans("process").size());
        for (String m : new String[]{"messaging.client.operation.duration", "messaging.process.duration",
            "messaging.client.sent.messages", "messaging.client.consumed.messages"}) {
            assertNull(m, f.agent().getMetricStore().find(m));
        }
    }

    @Test
    public void groupOffRegistersNoProbeAndDeclaresNoMetric() {
        callsLeaveNoTrace();
    }

    @Test
    public void tracerOffRegistersNoProbeAndDeclaresNoMetric() {
        stopAgent();
        tracer = false;
        startAgent();
        callsLeaveNoTrace();
    }
}
