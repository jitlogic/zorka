package com.jitlogic.zorka.instrument.messaging.pulsar;

import org.junit.Before;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;

/**
 * Application objects that fail the {@code messaging/pulsar} glue (callback chain walk, {@code Messages} copy,
 * metadata writes) leave the calls' results unchanged; nothing reaches the processor guard (AC 2). The
 * fault-injection kit ({@code FaultInjectionUnitTest}) covers every processor with nulls, wrong types and hostile
 * objects.
 */
public class PulsarFaultUnitTest extends PulsarTestBase {

    @Before
    public void startAgent() {
        start();
    }

    @Test
    public void aChainThatCannotBeWalkedStillEndsTheHeadSpanOnce() {
        for (String shape : new String[]{"throwingNext", "cyclic", "foreignNext"}) {
            out.clear();
            Map<String, Object> r = run("send", opts("shape", shape));

            assertEquals(shape, 1, r.get("completed"));
            assertEquals(shape + describe(out), 1, spans("send").size());
        }
        assertEquals(3L, zabbix("messaging.sent.count[]"));
        assertNoSpyErrors();
    }

    @Test
    public void aBatchThatCannotBeIteratedLeavesReceiveAndNackUnchanged() {
        Map<String, Object> o = opts("listener", "client", "receive", "hostileBatch");
        Map<String, Object> r = run("listen", o);

        assertEquals(3, r.get("receive"));
        assertEquals(1, spans("receive").size());
        assertEquals(-1, call("nack", opts("nack", "hostile")));
        assertEquals(0L, zabbix("messaging.pulsar.nacked.count[]"));
        assertNoSpyErrors();
    }
}
