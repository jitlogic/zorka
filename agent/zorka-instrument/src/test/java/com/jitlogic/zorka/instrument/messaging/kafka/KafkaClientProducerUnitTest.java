package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class KafkaClientProducerUnitTest extends KafkaTestBase {

    private static final String TIMEOUT = "org.apache.kafka.common.errors.TimeoutException";

    private Map<String, Object> sendAndAck(boolean bridge, boolean oneArg) {
        return run("sendAndComplete", bridge, oneArg, null, null, 3, 42L, null);
    }

    private void assertOneAckedSend(Map<String, Object> r) {
        assertEquals(1, r.get("completed"));
        assertEquals(true, r.get("done"));
        TraceRecord span = onlySpan("send");
        assertEquals("messaging", name(span.getMarker().getTraceId()));
        assertEquals("kafka", attr(span, "messaging.system"));
        assertEquals("send", attr(span, "messaging.operation.type"));
        assertEquals("send", attr(span, "messaging.operation.name"));
        assertEquals(TOPIC, attr(span, "messaging.destination.name"));
        assertEquals("3", attr(span, "messaging.destination.partition.id"));
        assertEquals(42L, attr(span, "messaging.kafka.offset"));
        assertEquals("producer-1", attr(span, "messaging.client.id"));
        assertEquals("PRODUCER", attr(span, "span.kind"));
        assertFalse(isError(span));
        assertEquals("one injection, with the Span's own ids", Collections.singletonList(traceparent(span)),
            r.get("traceparent"));
        assertNull("no second injection linking the Span to itself", attr(span, "zorka.links"));
        assertNull("slot empty after send", probes().slotValue());
        assertEquals(Collections.singletonMap("[kafka, send, orders, null, null]", 1L), series(SENT));
        assertEquals(Collections.singletonMap("[kafka, send, orders, null]", 1L), series(OPERATION));
    }

    @Test
    public void aSendThroughTheBridgeConstructorIsOneSpanEndedByTheAck() {
        assertOneAckedSend(sendAndAck(true, true));
    }

    @Test
    public void aSendThroughThePrivateConstructorAloneIsOneSpanEndedByTheAck() {
        assertOneAckedSend(sendAndAck(false, false));
    }

    @Test
    public void aSendToAReplyTopicKeepsItsNameOnTheSpanAndLabelsMetricsTemporary() {
        replyTopics().register(TOPIC);

        run("sendAndComplete", true, true, null, null, 3, 42L, null);

        TraceRecord span = onlySpan("send");
        assertEquals(TOPIC, attr(span, "messaging.destination.name"));
        assertEquals(Boolean.TRUE, attr(span, "messaging.destination.temporary"));
        assertEquals(Collections.singletonMap("[kafka, send, (temporary), null, null]", 1L), series(SENT));
        assertEquals(Collections.singletonMap("[kafka, send, (temporary), null]", 1L), series(OPERATION));
    }

    @Test
    public void aSendToAnOrdinaryTopicHasNoTemporaryFlag() {
        replyTopics().register("replies");

        run("sendAndComplete", true, true, null, null, 3, 42L, null);

        assertNull(attr(onlySpan("send"), "messaging.destination.temporary"));
        assertEquals(Collections.singletonMap("[kafka, send, orders, null, null]", 1L), series(SENT));
    }

    @Test
    public void thePartitionTheRecordNamesIsKeptOverTheAcksOne() {
        run("sendAndComplete", true, false, null, 1, 3, 42L, null);

        assertEquals("1", attr(onlySpan("send"), "messaging.destination.partition.id"));
    }

    @Test
    public void anErrorPassedToOnCompletionEndsTheSpanWithItsType() {
        Map<String, Object> r = run("sendAndComplete", true, false, null, null, 3, 42L, "Expiring 1 record(s)");

        assertEquals("Expiring 1 record(s)", r.get("callbackError"));
        TraceRecord span = onlySpan("send");
        assertTrue(isError(span));
        assertEquals(TIMEOUT, attr(span, "error.type"));
        assertNull(attr(span, "messaging.kafka.offset"));
        assertNull(probes().slotValue());
        assertEquals(Collections.singletonMap("[kafka, send, orders, null, " + TIMEOUT + "]", 1L), series(SENT));
        assertEquals(Collections.singletonMap("[kafka, send, orders, null] " + TIMEOUT, 1L), series(OPERATION));
    }

    @Test
    public void aReturnedFutureFailureEndsTheSpanWithItsCause() {
        Map<String, Object> r = run("sendFailing", "failure", true);

        assertEquals("org.apache.kafka.clients.producer.KafkaProducer$FutureFailure", r.get("returned"));
        assertEquals(TIMEOUT, r.get("cause"));
        TraceRecord span = onlySpan("send");
        assertTrue(isError(span));
        assertEquals(TIMEOUT, attr(span, "error.type"));
        assertNull(probes().slotValue());
        assertEquals(Collections.singletonMap("[kafka, send, orders, null, " + TIMEOUT + "]", 1L), series(SENT));
        assertEquals(Collections.singletonMap("[kafka, send, orders, null] " + TIMEOUT, 1L), series(OPERATION));
    }

    @Test
    public void aSendInTheFailureCallbackKeepsTheOuterSendsSlotAndEndsItsOwnSpanByItsAck() {
        Map<String, Object> r = run("nestedSendInFailureCallback");

        assertEquals(1, r.get("completed"));
        List<TraceRecord> spans = spans("send");
        assertEquals(describe(spans), 2, spans.size());
        TraceRecord outer = pick(spans, "orders");
        TraceRecord inner = pick(spans, "orders-dlq");
        assertTrue(isError(outer));
        assertEquals(TIMEOUT, attr(outer, "error.type"));
        assertFalse(isError(inner));
        assertNull(attr(inner, "error.type"));
        assertEquals(9L, attr(inner, "messaging.kafka.offset"));
        assertNull(probes().slotValue());
        Map<String, Long> sent = new java.util.TreeMap<String, Long>(series(SENT));
        assertEquals(2, sent.size());
        assertEquals(Long.valueOf(1L), sent.get("[kafka, send, orders, null, " + TIMEOUT + "]"));
        assertEquals(Long.valueOf(1L), sent.get("[kafka, send, orders-dlq, null, null]"));
    }

    private TraceRecord pick(List<TraceRecord> spans, String topic) {
        for (TraceRecord s : spans) {
            if (topic.equals(attr(s, "messaging.destination.name"))) {
                return s;
            }
        }
        throw new AssertionError(topic + " in " + describe(spans));
    }

    @Test
    public void anExceptionThrownFromSendEndsTheSpanAndReachesTheCaller() {
        Map<String, Object> r = run("sendFailing", "throw", false);

        assertEquals("java.lang.IllegalStateException: Cannot perform operation after producer has been closed",
            r.get("thrown"));
        TraceRecord span = onlySpan("send");
        assertTrue(isError(span));
        assertEquals("java.lang.IllegalStateException", attr(span, "error.type"));
        assertNull(probes().slotValue());
        assertEquals(Collections.singletonMap("[kafka, send, orders, null, java.lang.IllegalStateException]", 1L),
            series(SENT));
    }

    @Test
    public void aTraceparentTheApplicationSetIsKeptByteIdenticalAndBecomesALink() {
        String preset = "00-" + T + "-" + S + "-01";
        Map<String, Object> r = run("sendAndComplete", true, true, preset, null, 0, 1L, null);

        assertEquals(Collections.singletonList(preset), r.get("traceparent"));
        assertEquals(T + "-" + S, attr(onlySpan("send"), "zorka.links"));
    }

    @Test
    public void aResentRecordLinksToTheFirstSpanWithoutWritingOrThrowing() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = run("resend", true);

        assertEquals(2, r.get("completed"));
        List<TraceRecord> spans = spans("send");
        assertEquals(describe(spans), 2, spans.size());
        TraceRecord first = pick(spans, true);
        TraceRecord second = pick(spans, false);
        assertEquals(Collections.singletonList(traceparent(first)), r.get("traceparent"));
        assertEquals(ctx(first).getTraceIdHex() + "-" + ctx(first).getSpanIdHex(), attr(second, "zorka.links"));
        assertEquals("e2e_seq and one traceparent", 2, r.get("writes"));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
        assertEquals(Collections.singletonMap("[kafka, send, orders, null, null]", 2L), series(SENT));
    }

    /** The first send's Span (no link) or the second's. */
    private TraceRecord pick(List<TraceRecord> spans, boolean first) {
        for (TraceRecord s : spans) {
            if ((attr(s, "zorka.links") == null) == first) {
                return s;
            }
        }
        throw new AssertionError(describe(spans));
    }

    @Test
    public void readOnlyHeadersAreSkippedWithoutAnExceptionAndTheSendGoesOn() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> r = run("sendReadOnly");

        assertEquals(1, r.get("completed"));
        assertEquals(Collections.emptyList(), r.get("traceparent"));
        assertEquals("one failed write attempt", 1, r.get("writes"));
        assertEquals("PRODUCER", attr(onlySpan("send"), "span.kind"));
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
