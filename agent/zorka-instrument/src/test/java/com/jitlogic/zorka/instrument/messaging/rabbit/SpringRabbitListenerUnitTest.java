package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code SPRING_RABBIT_LISTENER} over the fakes: consumer roots of listener containers. */
public class SpringRabbitListenerUnitTest extends RabbitTestBase {

    private static Map<String, Object> headers(String traceparent) {
        return Collections.<String, Object>singletonMap("traceparent", traceparent);
    }

    @Test
    public void aListenerDeliveryIsAProcessRootParentedToThePublish() {
        Map<String, Object> sent = run("templateSend", opts("exchange", "ex", "routingKey", "rk"));
        TraceRecord publish = onlySpan("send");

        Map<String, Object> r = run("listener", opts("headers", wire(sent), "exchange", "ex", "routingKey", "rk",
            "queue", "q"));

        assertEquals(1, r.get("received"));
        TraceRecord root = onlySpan("process");
        assertEquals("messaging", name(root.getMarker().getTraceId()));
        assertEquals("executeListener", name(root.getMethodId()));
        assertEquals(ctx(publish).getTraceIdHex(), ctx(root).getTraceIdHex());
        assertEquals(ctx(publish).getSpanId(), ctx(root).getParentId());
        assertEquals("ex:rk:q", attr(root, "messaging.destination.name"));
        assertEquals("rk", attr(root, "messaging.rabbitmq.destination.routing_key"));
        assertEquals("process", attr(root, "messaging.operation.name"));
        assertEquals("m-1", attr(root, "messaging.message.id"));
        assertEquals(1L, ((Number) attr(root, "messaging.rabbitmq.message.delivery_tag")).longValue());
        assertEquals(1, ((Number) attr(root, "messaging.message.body.size")).intValue());
        assertEquals("10.0.0.5", attr(root, "server.address"));
        assertEquals("conn-1", attr(root, "messaging.client.id"));
        assertEquals("text/plain", attr(root, "messaging.rabbitmq.message.content_type"));
        assertEquals(4, ((Number) attr(root, "messaging.rabbitmq.message.priority")).intValue());
        assertEquals(traceparent(publish), attr(root, "messaging.rabbitmq.message.header.traceparent"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(PROCESS));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(CONSUMED));
    }

    @Test
    public void aReplyToTheDirectReplyToQueueIsLabelledTemporary() {
        run("listener", opts("exchange", "", "routingKey", "amq.rabbitmq.reply-to.g1h2", "queue",
            "amq.rabbitmq.reply-to"));

        TraceRecord root = onlySpan("process");
        assertEquals("amq.rabbitmq.reply-to.g1h2:amq.rabbitmq.reply-to", attr(root, "messaging.destination.name"));
        assertEquals(Boolean.TRUE, attr(root, "messaging.destination.temporary"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, (temporary), null]", 1L), series(CONSUMED));
    }

    @Test
    public void aBatchIsOneRootLinkingEveryMessage() {
        Map<String, Object> r = run("listener", opts("batch", 3, "batchTrace", T, "exchange", "", "routingKey", "q",
            "queue", "q"));

        assertEquals(3, r.get("received"));
        TraceRecord root = onlySpan("process");
        assertTrue("a batch has no parent", ctx(root) == null || ctx(root).getParentId() == 0L);
        assertEquals(T + "-0000000000000001 " + T + "-0000000000000002 " + T + "-0000000000000003",
            attr(root, "zorka.links"));
        assertEquals(3, ((Number) attr(root, "messaging.batch.message_count")).intValue());
        assertEquals("q:q", attr(root, "messaging.destination.name"));
        assertNull("no message id for a batch", attr(root, "messaging.message.id"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 3L), series(CONSUMED));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(PROCESS));
    }

    @Test
    public void aBatchOfTwentyKeepsSixteenLinksAndCountsTheRest() {
        run("listener", opts("batch", 20, "batchTrace", T, "exchange", "", "routingKey", "q", "queue", "q"));

        TraceRecord root = onlySpan("process");
        assertEquals(16, ((String) attr(root, "zorka.links")).split(" ").length);
        assertEquals(4, ((Number) attr(root, "zorka.links.dropped")).intValue());
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 20L), series(CONSUMED));
    }

    @Test
    public void aFailingListenerIsAnErrorRoot() {
        Map<String, Object> r = run("listener", opts("headers", headers("00-" + T + "-" + S + "-01"),
            "exchange", "", "routingKey", "q", "queue", "q", "fails", true));

        assertEquals("listener failed", r.get("error"));
        TraceRecord root = onlySpan("process");
        assertTrue(isError(root));
        assertEquals("java.lang.IllegalStateException", attr(root, "error.type"));
        assertEquals(T, ctx(root).getTraceIdHex());
    }

    @Test
    public void aDirectContainerDeliveryIsExactlyOneRootMadeByExecuteListener() {
        Map<String, Object> r = run("roundTrip", opts("queue", "q", "consumer", "dmlc", "count", 1));

        assertEquals(1, r.get("received"));
        TraceRecord publish = onlySpan("send");
        TraceRecord root = onlySpan("process");
        assertEquals("executeListener", name(root.getMethodId()));
        assertEquals(ctx(publish).getSpanId(), ctx(root).getParentId());
        assertEquals("q:q", attr(root, "messaging.destination.name"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(CONSUMED));
    }
}
