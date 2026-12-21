package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * {@code RABBIT_AMQP1_HANDLER} and {@code RABBIT_AMQP1_SETTLE} over the AMQP 1.0 client and spring-rabbitmq-client
 * fakes (acceptance item 4): a consumer root per delivery, its parent from the message, the disposition of the first
 * settle and the error of a delivery Spring's container requeues or discards.
 */
public class RabbitAmqp1ConsumerUnitTest extends RabbitTestBase {

    private static final String AMQP1 = "com.example.rabbitapp.RabbitAmqp1Scenarios";
    private static final String PRESET = "00-" + T + "-" + S + "-01";

    @SuppressWarnings("unchecked")
    private Map<String, Object> consume(Map<String, Object> opts) {
        return (Map<String, Object>) app.call(AMQP1, "consume", opts);
    }

    @Test
    public void aHandlerIsARootParentedToTheMessageContextWithTheQueueAsDestination() {
        Map<String, Object> r = consume(opts("queue", "orders", "handler", "app", "traceparent", PRESET,
            "messageId", "m", "settle", "requeue"));

        assertEquals("requeued, then accepted", 2, r.get("delivered"));
        assertEquals(Arrays.asList("REQUEUED", "ACCEPTED"), r.get("settled"));
        TraceRecord root = spans("process").get(0);
        assertEquals("handle", name(root.getMethodId()));
        assertEquals(T, ctx(root).getTraceIdHex());
        assertEquals(S, Long.toHexString(ctx(root).getParentId()));
        assertEquals("orders", attr(root, "messaging.destination.name"));
        assertEquals("1.0", attr(root, "network.protocol.version"));
        assertEquals("m-0", attr(root, "messaging.message.id"));
        assertEquals("requeued", attr(root, "messaging.amqp.disposition"));
        assertEquals("accepted", attr(spans("process").get(1), "messaging.amqp.disposition"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, orders, null]", 2L), series(CONSUMED));
        assertEquals(Collections.singletonMap("[rabbitmq, process, orders, null]", 2L), series(PROCESS));
    }

    @Test
    public void anAcceptedDeliveryIsNoError() {
        consume(opts("queue", "q", "handler", "app", "count", 2));

        List<TraceRecord> roots = spans("process");
        assertEquals(2, roots.size());
        for (TraceRecord root : roots) {
            assertEquals("accepted", attr(root, "messaging.amqp.disposition"));
            assertFalse(isError(root));
        }
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 2L), series(CONSUMED));
    }

    @Test
    public void onlyTheFirstSettleCounts() {
        Map<String, Object> r = consume(opts("queue", "q", "handler", "app", "settle", "accept,discard"));

        assertEquals(Collections.singletonList("ACCEPTED"), r.get("settled"));
        TraceRecord root = onlySpan("process");
        assertEquals("accepted", attr(root, "messaging.amqp.disposition"));
        assertFalse(isError(root));
    }

    @Test
    public void aSettleOutsideAnyTraceDoesNothing() {
        Map<String, Object> r = consume(opts("queue", "q", "handler", "app", "settle", "later"));

        assertEquals(Collections.singletonList("ACCEPTED"), r.get("settled"));
        TraceRecord root = onlySpan("process");
        assertNull(attr(root, "messaging.amqp.disposition"));
        assertFalse(isError(root));
    }

    @Test
    public void aFailingSpringListenerIsRequeuedAndItsRootMarkedAsError() {
        Map<String, Object> r = consume(opts("queue", "q", "handler", "spring", "failFirst", true, "count", 2,
            "published", true));

        assertEquals(Arrays.asList("hello 0", "hello 1"), r.get("received"));
        assertEquals(Arrays.asList("REQUEUED", "REQUEUED", "ACCEPTED", "ACCEPTED"), r.get("settled"));
        List<TraceRecord> roots = spans("process");
        assertEquals(4, roots.size());
        List<TraceRecord> sends = spans("send");
        assertEquals(2, sends.size());
        int errors = 0;
        for (TraceRecord root : roots) {
            assertTrue(name(root.getClassId()).endsWith("RabbitAmqpListenerContainer$ConsumerMessageHandler"));
            if (isError(root)) {
                errors++;
                assertEquals("requeued", attr(root, "messaging.amqp.disposition"));
                assertEquals("requeued", attr(root, "error.type"));
            } else {
                assertEquals("accepted", attr(root, "messaging.amqp.disposition"));
            }
            long parent = ctx(root).getParentId();
            assertTrue(parent == ctx(sends.get(0)).getSpanId() || parent == ctx(sends.get(1)).getSpanId());
        }
        assertEquals(2, errors);
        assertEquals("the handler returned normally: no error label on the metric",
            Collections.singletonMap("[rabbitmq, process, q, null]", 4L), series(PROCESS));
    }

    @Test
    public void aDiscardedDeliveryIsMarkedAsError() {
        consume(opts("queue", "q", "handler", "spring", "fails", true, "requeue", false));

        TraceRecord root = onlySpan("process");
        assertTrue(isError(root));
        assertEquals("discarded", attr(root, "messaging.amqp.disposition"));
        assertEquals("discarded", attr(root, "error.type"));
    }

    @Test
    public void aHandlerThatThrowsIsAnErrorRoot() {
        try {
            consume(opts("queue", "q", "handler", "app", "fails", true));
            fail("the handler's exception must reach the caller");
        } catch (IllegalStateException e) {
            assertEquals("handler failed", e.getMessage());
        }
        TraceRecord root = onlySpan("process");
        assertTrue(isError(root));
        assertEquals("java.lang.IllegalStateException", attr(root, "error.type"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null] java.lang.IllegalStateException", 1L),
            series(PROCESS));
    }

    @Test
    public void aPreSettledContextHasNoDestinationButStillARoot() {
        consume(opts("queue", "q", "handler", "app", "preSettled", true));

        TraceRecord root = onlySpan("process");
        assertNull(attr(root, "messaging.destination.name"));
        assertNull(attr(root, "messaging.amqp.disposition"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, null, null]", 1L), series(CONSUMED));
    }
}
