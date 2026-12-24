package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code SPRING_AMQP_CLIENT_LISTENER}, {@code PROTONJ2_RECEIVE} and {@code PROTONJ2_DISPOSITION} through the fakes
 * (AC 4).
 */
public class AmqpConsumerUnitTest extends AmqpTestBase {

    private static final String CONSUMED = "messaging.consumed.count[amqp,process,orders]";
    private static final String PROCESS_CALLS = "messaging.process.calls[amqp,process,orders]";
    private static final String PROCESS_ERRORS = "messaging.process.errors[amqp,process,orders]";

    /** {@code tracer.distributed} of the next agent start. */
    private boolean dtrace = true;

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().dtrace(dtrace);
    }

    private void assertParentedToPublish(TraceRecord root) {
        TraceRecord publish = only("send");
        assertEquals(ctx(publish).getTraceIdHex(), ctx(root).getTraceIdHex());
        assertEquals(ctx(publish).getSpanId(), ctx(root).getParentId());
    }

    @Test
    public void aMessageListenerDeliveryIsAConsumerRootParentedToTheContextInTheMessage() {
        Map<String, Object> r = run("consume", opts("listener", "message"));

        assertEquals(Collections.singletonList("hello"), r.get("received"));
        TraceRecord root = only("process");
        assertEquals("messaging", name(root.getMarker().getTraceId()));
        assertEquals("process", attr(root, "messaging.operation.type"));
        assertEquals("orders", attr(root, "messaging.destination.name"));
        assertEquals("amqp", attr(root, "network.protocol.name"));
        assertEquals("CONSUMER", attr(root, "span.kind"));
        assertFalse(isError(root));
        assertParentedToPublish(root);
        assertEquals(1L, zabbix(CONSUMED));
        assertEquals(1L, zabbix(PROCESS_CALLS));
        assertEquals(0L, zabbix(PROCESS_ERRORS));
    }

    @Test
    public void anApplicationTraceparentInTheMessageIsTheParent() {
        run("consume", opts("listener", "message", "traceparent", "00-" + T + "-" + S + "-01"));

        TraceRecord root = only("process");
        assertEquals(T, ctx(root).getTraceIdHex());
        assertEquals(Long.parseUnsignedLong(S, 16), ctx(root).getParentId());
    }

    @Test
    public void aProtonDeliveryListenerRootHasNoParentAndTheAgentNeverDecodesTheDelivery() {
        Map<String, Object> r = run("consume", opts("listener", "delivery"));

        assertEquals(Collections.singletonList("raw"), r.get("received"));
        assertEquals(0, r.get("messageCalls"));
        TraceRecord root = only("process");
        TraceRecord publish = only("send");
        assertEquals("a root without parent", 0L, ctx(root).getParentId());
        assertNotEquals(ctx(publish).getTraceIdHex(), ctx(root).getTraceIdHex());
        assertEquals(1L, zabbix(CONSUMED));
    }

    @Test
    public void theListenerAdapterOfAmqpListenerIsParentedLikeAMessageListener() {
        Map<String, Object> r = run("consume", opts("listener", "adapter"));

        assertEquals(Collections.singletonList("hello"), r.get("received"));
        assertParentedToPublish(only("process"));
    }

    @Test
    public void aReleaseInsideTheRootIsItsDisposition() {
        Map<String, Object> r = run("consume", opts("listener", "delivery", "release", true, "autoAccept", false));

        assertEquals("RELEASED", r.get("state"));
        assertEquals("released", attr(only("process"), "messaging.amqp.disposition"));
    }

    @Test
    public void aFailingListenerWithManualAckIsAnErrorRootReleasedByTheContainer() {
        Map<String, Object> r = run("consume", opts("listener", "adapter", "fails", true, "autoAccept", false));

        assertEquals("boom", r.get("error"));
        assertEquals("RELEASED", r.get("state"));
        TraceRecord root = only("process");
        assertTrue(isError(root));
        assertEquals("java.lang.IllegalStateException", attr(root, "error.type"));
        assertEquals("released", attr(root, "messaging.amqp.disposition"));
        assertEquals(1L, zabbix(PROCESS_CALLS));
        assertEquals(1L, zabbix(PROCESS_ERRORS));
    }

    @Test
    public void anAcknowledgedDeliveryIsAccepted() {
        Map<String, Object> r = run("consume", opts("listener", "adapter", "ack", true, "autoAccept", false));

        assertEquals("ACCEPTED", r.get("state"));
        assertEquals("accepted", attr(only("process"), "messaging.amqp.disposition"));
    }

    @Test
    public void anAutoAcceptedDeliveryHasNoDisposition() {
        Map<String, Object> r = run("consume", opts("listener", "adapter"));

        assertEquals("ACCEPTED", r.get("state"));
        assertNull(attr(only("process"), "messaging.amqp.disposition"));
    }

    @Test
    public void aPullReceiveOutsideATraceGivesNoSpanAndNoCount() {
        Map<String, Object> r = run("pullOutsideTrace", 2);

        assertEquals(2, ((java.util.List<?>) r.get("pulled")).size());
        assertEquals(0, spans("receive").size());
        assertEquals(0L, zabbix("messaging.consumed.count[amqp,receive,orders]"));
    }

    @Test
    public void aPullReceiveInsideATraceIsAReceiveSpanAndCountsTheDelivery() {
        Map<String, Object> r = run("consume", opts("listener", "delivery", "pull", true));

        assertEquals(Collections.singletonList("work"), r.get("pulled"));
        TraceRecord receive = only("receive");
        assertEquals("work", attr(receive, "messaging.destination.name"));
        assertEquals(1L, zabbix("messaging.consumed.count[amqp,receive,work]"));
        assertEquals(1L, zabbix("messaging.client.calls[amqp,receive,work]"));
    }

    @Test
    public void theReceiveSpanIsAClientChildOfTheSpanAroundIt() {
        run("consume", opts("listener", "delivery", "pull", true));

        TraceRecord receive = only("receive");
        SpanContexts.assertChild(only("process"), receive);
        assertEquals("CLIENT", attr(receive, "span.kind"));
    }

    @Test
    public void withDistributedTracingOffTheReceiveSpanHasNoContextAndNoKind() {
        stopAgent();
        dtrace = false;
        startAgent();

        run("consume", opts("listener", "delivery", "pull", true));

        TraceRecord receive = only("receive");
        assertNull(ctx(receive));
        assertNull(attr(receive, "span.kind"));
    }

    @Test
    public void aDynamicReceiversDestinationIsTemporary() {
        run("consume", opts("listener", "message", "dynamic", true));

        TraceRecord root = only("process");
        assertEquals(Boolean.TRUE, attr(root, "messaging.destination.temporary"));
        assertEquals(1L, zabbix("messaging.consumed.count[amqp,process,(temporary)]"));
    }
}
