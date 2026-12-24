package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * {@code PULSAR_RECEIVE}, {@code PULSAR_NACK}, redelivery and the group switches through the fakes (AC 5).
 */
public class PulsarConsumerUnitTest extends PulsarTestBase {

    private static final String RECEIVE = "[pulsar,receive," + TOPIC + ",billing]";

    private Map<String, Object> receiveInTrace(String kind, Object... more) {
        Map<String, Object> o = opts(more);
        o.put("listener", "client");
        o.put("receive", kind);
        o.put("properties", props("traceparent", "00-" + T + "-" + S + "-01"));
        return run("listen", o);
    }

    /** True when {@code child} is a record in the Call Tree of {@code root}. */
    private static boolean nested(TraceRecord root, TraceRecord child) {
        if (root.getChildren() != null) {
            for (TraceRecord c : root.getChildren()) {
                if (c == child || nested(c, child)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    public void aReceiveOutsideATraceGivesNoSpanAndNoCount() {
        start();
        assertEquals(1, call("receiveOutside", opts()));

        assertTrue(describe(out), out.isEmpty());
        assertEquals(0L, zabbix("messaging.consumed.count[]"));
    }

    @Test
    public void aReceiveInsideATraceIsAChildSpanLinkedToTheMessage() {
        start();
        Map<String, Object> r = receiveInTrace("receive");

        assertEquals(1, r.get("receive"));
        TraceRecord receive = only("receive");
        TraceRecord process = only("process");
        assertTrue(describe(out), nested(process, receive));
        assertEquals(T + "-" + S, attr(receive, "zorka.links"));
        assertEquals(TOPIC, attr(receive, "messaging.destination.name"));
        assertEquals("billing", attr(receive, "messaging.consumer.group.name"));
        assertEquals("7:0:-1", attr(receive, "messaging.message.id"));
        assertEquals(1L, zabbix("messaging.consumed.count" + RECEIVE));
    }

    @Test
    public void theReceiveSpanIsAClientChildOfTheSpanAroundIt() {
        start();
        receiveInTrace("receive");

        TraceRecord receive = only("receive");
        SpanContexts.assertChild(only("process"), receive);
        assertEquals("CLIENT", attr(receive, "span.kind"));
    }

    @Test
    public void withDistributedTracingOffTheReceiveSpanHasNoContextAndNoKind() {
        start("tracer.distributed", "no");
        receiveInTrace("receive");

        TraceRecord receive = only("receive");
        assertNull(ctx(receive));
        assertNull(attr(receive, "span.kind"));
    }

    @Test
    public void timedAndBatchReceivesInsideATraceCountTheirMessages() {
        start();
        receiveInTrace("receiveTimeout");
        out.clear();
        Map<String, Object> r = receiveInTrace("batchReceive", "count", 3);

        assertEquals(3, r.get("receive"));
        assertEquals(1, spans("process").size());
        assertEquals(1, spans("receive").size());
        assertEquals(1L + 3L, zabbix("messaging.consumed.count" + RECEIVE));
    }

    @Test
    public void aReceiveReturningNullHasNoLinkAndNoCount() {
        start();
        Map<String, Object> r = receiveInTrace("empty");

        assertEquals(-1, r.get("receive"));
        assertNull(attr(only("receive"), "zorka.links"));
        assertEquals(0L, zabbix("messaging.consumed.count" + RECEIVE));
    }

    @Test
    public void aNegativeAcknowledgementOfThreeMessagesDelegatingPerMessageAddsThree() {
        start();
        assertEquals(3, call("nack", opts("nack", "messages", "count", 3)));

        assertEquals(3L, zabbix("messaging.pulsar.nacked.count[" + TOPIC + ",billing]"));
        assertEquals(3L, zabbix("messaging.pulsar.nacked.count[]"));
    }

    @Test
    public void aMessageNackHasItsDestinationAndAnIdNackNone() {
        start();
        call("nack", opts("nack", "message"));
        call("nack", opts("nack", "id"));

        assertEquals(1L, zabbix("messaging.pulsar.nacked.count[" + TOPIC + ",billing]"));
        assertEquals(2L, zabbix("messaging.pulsar.nacked.count[]"));
        String discovery = String.valueOf(f.zabbix("messaging.pulsar.nacked.discovery[]"));
        assertTrue(discovery, discovery.contains(
            "{\"{#MESSAGING_DESTINATION_NAME}\":\"\",\"{#MESSAGING_CONSUMER_GROUP_NAME}\":\"billing\"}"));
    }

    @Test
    public void aRedeliveredMessageHasItsCountAndIsCounted() {
        start();
        run("listen", opts("listener", "spring", "redelivery", 2));

        TraceRecord root = only("process");
        assertEquals(2, attr(root, "messaging.pulsar.message.redelivery_count"));
        assertEquals(1L, zabbix("messaging.pulsar.redelivered.count[" + TOPIC + ",billing]"));
    }

    @Test
    public void aFirstDeliveryHasNoRedeliveryCount() {
        start();
        run("listen", opts("listener", "spring"));

        assertNull(attr(only("process"), "messaging.pulsar.message.redelivery_count"));
        assertEquals(0L, zabbix("messaging.pulsar.redelivered.count[]"));
    }

    @Test
    public void withTheGroupOffNoProbeIsRegisteredAndNoMetricExported() {
        start("pulsar.instrument", "no");
        run("listen", opts("listener", "spring"));
        call("nack", opts("nack", "message"));

        for (String sdef : f.sdefs().keySet()) {
            assertFalse(sdef, sdef.contains("PULSAR"));
        }
        assertTrue(describe(out), out.isEmpty());
        for (String key : new String[]{"messaging.consumed.count[]", "messaging.pulsar.nacked.count[]",
            "messaging.pulsar.redelivered.count[]"}) {
            try {
                f.zabbix(key);
                fail(key + " must be unknown");
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("unknown key"));
            }
        }
    }

    @Test
    public void withTheTracerOffListenersCountAndNacksRemainButNoSpanAndNoSend() {
        start("tracer", "no");
        run("listen", opts("listener", "spring"));
        run("send", opts());

        assertTrue(f.sdefs().containsKey("PULSAR_LISTENER"));
        assertTrue(f.sdefs().containsKey("SPRING_PULSAR_LISTENER"));
        assertTrue(f.sdefs().containsKey("PULSAR_NACK"));
        assertFalse(f.sdefs().containsKey("PULSAR_SEND"));
        assertFalse(f.sdefs().containsKey("PULSAR_RECEIVE"));
        assertTrue(describe(out), out.isEmpty());
        assertEquals(1L, zabbix("messaging.consumed.count[pulsar,process," + TOPIC + ",billing]"));
        assertEquals(0L, zabbix("messaging.sent.count[]"));
    }
}
