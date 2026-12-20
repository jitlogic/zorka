package com.jitlogic.zorka.instrument.libs.grpc;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code grpc.instrument = no} and {@code tracer = no}: no Probe, no metric (AC 3). */
public class GrpcModuleKeysUnitTest extends GrpcTestBase {

    private boolean tracer = true;

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().tracer(tracer).prop("grpc.instrument", tracer ? "no" : "yes");
    }

    private void callsLeaveNoTrace() {
        run("serverUnary", "OK", Collections.emptyMap());
        run("clientUnary", "OK", null, new String[0]);
        for (String sdef : f.sdefs().keySet()) {
            assertTrue(sdef, !sdef.startsWith("GRPC_"));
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
