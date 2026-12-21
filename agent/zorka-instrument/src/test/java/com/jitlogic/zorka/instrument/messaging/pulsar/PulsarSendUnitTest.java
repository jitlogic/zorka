package com.jitlogic.zorka.instrument.messaging.pulsar;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code PULSAR_SEND} and {@code PULSAR_SEND_COMPLETE} through the fakes (AC 4). */
public class PulsarSendUnitTest extends PulsarTestBase {

    @Before
    public void startAgent() {
        start();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> sentProps(Map<String, Object> r, int i) {
        return ((List<Map<String, String>>) r.get("properties")).get(i);
    }

    @Test
    public void aSingleSendIsOneProducerAsyncSpanEndedAtSendComplete() {
        Map<String, Object> r = run("send", opts());

        assertEquals(1, r.get("completed"));
        TraceRecord span = only("send");
        assertEquals("messaging", name(span.getMarker().getTraceId()));
        assertEquals("send", attr(span, "messaging.operation.type"));
        assertEquals(TOPIC, attr(span, "messaging.destination.name"));
        assertNull(attr(span, "messaging.destination.partition.id"));
        assertEquals("PRODUCER", attr(span, "span.kind"));
        assertFalse(isError(span));
        assertEquals(1L, zabbix("messaging.sent.count[pulsar,send," + TOPIC + ",]"));
        assertEquals(1L, zabbix("messaging.client.calls[]"));
        assertEquals(0L, zabbix("messaging.client.errors[]"));
        assertNoSpyErrors();
    }

    @Test
    public void aBatchChainOfThreeEndedThroughItsHeadGivesThreeSpansEachEndedOnce() {
        long sent = 0;
        for (String shape : new String[]{"default", "direct"}) {
            out.clear();
            Map<String, Object> r = run("send", opts("count", 3, "completions", 2, "shape", shape));

            assertEquals(shape, 3, r.get("completed"));
            List<TraceRecord> spans = spans("send");
            assertEquals(shape + describe(out), 3, spans.size());
            Set<Long> ids = new HashSet<Long>();
            for (int i = 0; i < 3; i++) {
                ids.add(ctx(spans.get(i)).getSpanId());
            }
            assertEquals(shape, 3, ids.size());
            sent += 3;
            assertEquals(shape, sent, zabbix("messaging.sent.count[]"));
            assertEquals(shape, sent, zabbix("messaging.client.calls[]"));
        }
    }

    @Test
    public void aSendFailingSynchronouslyInsideAnotherCompletionEndsItsOwnSpan() {
        for (String shape : new String[]{"legacy", "default", "direct"}) {
            out.clear();
            Map<String, Object> r = run("send", opts("shape", shape,
                "resendFailing", new IllegalStateException("producer closed")));

            assertEquals(shape, 2, r.get("completed"));
            assertEquals(shape, 1, r.get("failed"));
            List<TraceRecord> spans = spans("send");
            assertEquals(shape + describe(out), 2, spans.size());
            int errors = 0;
            for (TraceRecord span : spans) {
                errors += isError(span) ? 1 : 0;
            }
            assertEquals(shape, 1, errors);
        }
        assertEquals(6L, zabbix("messaging.sent.count[]"));
        assertEquals(3L, zabbix("messaging.client.errors[]"));
        assertNoSpyErrors();
    }

    @Test
    public void bothCallbackShapesWithAnExceptionSetErrorTypeToItsClassName() {
        for (String shape : new String[]{"legacy", "default", "direct"}) {
            out.clear();
            Map<String, Object> r = run("send", opts("shape", shape, "error", new TimeoutException("send timeout")));

            assertEquals(1, r.get("failed"));
            TraceRecord span = only("send");
            assertTrue(shape, isError(span));
            assertEquals(shape, "java.util.concurrent.TimeoutException", attr(span, "error.type"));
        }
        assertEquals(3L, zabbix("messaging.sent.count[]"));
        assertEquals(3L, zabbix("messaging.client.errors[]"));
    }

    @Test
    public void theMessageGetsATraceparentWithTheSpanIdOfTheAsyncSpan() {
        Map<String, Object> r = run("send", opts());

        TraceRecord span = only("send");
        assertEquals(traceparent(span), sentProps(r, 0).get("traceparent"));
        assertEquals(0L, ctx(span).getParentId());
    }

    @Test
    public void anApplicationTraceparentStaysByteIdenticalAndBecomesALink() {
        String preset = "00-" + T + "-" + S + "-01";
        Map<String, Object> r = run("send", opts("properties", props("traceparent", preset)));

        assertEquals(Collections.singletonMap("traceparent", preset), sentProps(r, 0));
        assertEquals(T + "-" + S, attr(only("send"), "zorka.links"));
    }

    @Test
    public void aThrowingAddPropertyLeavesTheSendUnchangedWithoutAgentError() {
        Map<String, Object> r = run("send", opts("failAddProperty", new IllegalStateException("read only")));

        assertEquals(1, r.get("completed"));
        assertEquals(0, r.get("failed"));
        assertTrue(sentProps(r, 0).isEmpty());
        assertEquals(1, spans("send").size());
        assertNoSpyErrors();
    }

    @Test
    public void aShortTopicNameGivesTheFullNameAsDestination() {
        run("send", opts("topic", "orders-partition-2"));
        run("send", opts("topic", "acme/billing/orders"));

        List<TraceRecord> spans = spans("send");
        assertEquals(describe(out), 2, spans.size());
        assertEquals(TOPIC, attr(spans.get(0), "messaging.destination.name"));
        assertEquals("2", attr(spans.get(0), "messaging.destination.partition.id"));
        assertEquals("persistent://acme/billing/orders", attr(spans.get(1), "messaging.destination.name"));
    }

    @Test
    public void aPartitionTopicGivesTheTopicAsDestinationAndThePartitionId() {
        run("send", opts("topic", TOPIC + "-partition-3"));

        TraceRecord span = only("send");
        assertEquals(TOPIC, attr(span, "messaging.destination.name"));
        assertEquals("3", attr(span, "messaging.destination.partition.id"));
    }
}
