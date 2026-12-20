package com.jitlogic.zorka.instrument.libs.grpc;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;

/** Like every Module's Spans, the gRPC Async Spans carry the agent attributes ({@code agent.attrs.*}). */
public class GrpcModuleAgentAttrsUnitTest extends GrpcTestBase {

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().prop("agent.attrs.local.service", "grpc-svc");
    }

    @Test
    public void theServerSpanCarriesTheAgentAttributes() {
        run("serverUnary", "OK", Collections.emptyMap());
        TraceRecord span = onlyRpcSpan();
        assertEquals("grpc-svc", attr(span, "local.service"));
    }

    @Test
    public void theClientSpanCarriesTheAgentAttributes() {
        run("clientUnary", "OK", null, new String[0]);
        TraceRecord span = onlyRpcSpan();
        assertEquals("grpc-svc", attr(span, "local.service"));
    }
}
