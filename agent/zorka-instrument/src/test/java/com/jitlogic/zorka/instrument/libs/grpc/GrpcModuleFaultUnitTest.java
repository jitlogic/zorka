package com.jitlogic.zorka.instrument.libs.grpc;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Application objects that fail every access of the {@code libs/grpc} Probes (metadata carrier, descriptor, status)
 * leave the calls' results unchanged and still end both Spans once; nothing reaches the processor guard (AC 2).
 * The fault-injection kit ({@code FaultInjectionUnitTest}) covers every processor with nulls, wrong types and
 * hostile objects.
 */
public class GrpcModuleFaultUnitTest extends GrpcTestBase {

    @Test
    public void hostileMetadataDescriptorAndStatusLeaveTheCallsUnchangedAndEndBothSpans() {
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = run("hostileCalls");

        assertEquals(Collections.singletonList("echo hello"), r.get("server"));
        assertEquals(Boolean.TRUE, r.get("serverStatus"));
        assertEquals(Boolean.TRUE, r.get("clientStatus"));
        List<TraceRecord> spans = rpcSpans();
        assertEquals(describe(spans), 2, spans.size());
        for (TraceRecord s : spans) {
            assertNull(attr(s, "rpc.service"));
            assertEquals("grpc", attr(s, "rpc.system"));
        }
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        assertEquals(1L, zabbix("rpc.server.calls[]"));
        assertEquals(1L, zabbix("rpc.client.calls[]"));
    }
}
