package com.jitlogic.zorka.instrument.libs.rsocket;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;


import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code rsocket.instrument = no} and {@code tracer = no}: no Probe, no metric (AC 3). */
public class RSocketModuleKeysUnitTest extends RSocketTestBase {

    private boolean tracer = true;

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().tracer(tracer).prop("rsocket.instrument", tracer ? "no" : "yes");
    }

    private void callsLeaveNoTrace() {
        request("rr", "echo", "hello", null, "spring", "payload");
        request("fnf", "echo", "hello", null, "spring", "none");
        respond("rr", zipkinMetadata("echo", T, S, null), "hi", "none", false);
        respond("fnf", zipkinMetadata("echo", T, S, null), "hi", "none", false);
        for (String sdef : f.sdefs().keySet()) {
            assertTrue(sdef, !sdef.startsWith("RSOCKET_"));
        }
        assertEquals(describe(out), 0, rpcSpans().size());
        assertNull(f.agent().getMetricStore().find("rpc.server.duration"));
        assertNull(f.agent().getMetricStore().find("rpc.client.duration"));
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
