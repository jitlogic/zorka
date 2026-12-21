package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@code RABBIT_CLIENT_PUBLISH} and {@code RABBIT_CLIENT_CONSUMER} over the amqp-client fakes. */
public class RabbitClientUnitTest extends RabbitTestBase {

    private static final String PRESET = "00-" + T + "-" + S + "-01";

    @Test
    public void aRawPublishIsOneSpanAndWritesNothingIntoTheHeaders() {
        Map<String, Object> r = run("rawPublish", opts("messageId", "m-9"));

        TraceRecord s = onlySpan("send");
        assertEquals("basicPublish", name(s.getMethodId()));
        assertEquals("raw", attr(s, "messaging.destination.name"));
        assertEquals("PRODUCER", attr(s, "span.kind"));
        assertEquals("m-9", attr(s, "messaging.message.id"));
        assertEquals(5, ((Number) attr(s, "messaging.message.body.size")).intValue());
        assertEquals("10.0.0.5", attr(s, "server.address"));
        assertEquals(5672, ((Number) attr(s, "server.port")).intValue());
        assertEquals(Collections.emptyMap(), wire(r));
        assertEquals(Collections.emptyMap(), r.get("appHeaders"));
        assertEquals(Collections.singletonMap("[rabbitmq, send, raw, null, null]", 1L), series(SENT));
    }

    @Test
    public void anApplicationTraceparentInTheHeadersBecomesALink() {
        Map<String, Object> r = run("rawPublish", opts("traceparent", PRESET, "longString", true));

        assertEquals(PRESET, wire(r).get("traceparent"));
        assertEquals(1, ((Map<?, ?>) r.get("appHeaders")).size());
        assertEquals(T + "-" + S, attr(onlySpan("send"), "zorka.links"));
    }

    @Test
    public void readOnlyOrMissingHeadersAreFine() {
        run("rawPublish", opts("headers", "readOnly"));
        run("rawPublish", opts("headers", "none"));
        assertEquals(2, spans("send").size());
    }

    @Test
    public void everyArityAndTheByteBufferFormIsOneSpan() {
        run("rawPublish", opts("arity", 4));
        run("rawPublish", opts("arity", 5));
        run("rawPublish", opts("arity", 6));
        run("rawPublish", opts("arity", 6, "modern", true));
        run("rawPublish", opts("byteBuffer", true));

        assertEquals(5, spans("send").size());
        assertEquals(5, ((Number) attr(spans("send").get(4), "messaging.message.body.size")).intValue());
        assertEquals(Collections.singletonMap("[rabbitmq, send, raw, null, null]", 5L), series(SENT));
    }

    @Test
    public void aTemplateSendThroughChannelNIsStillOneSpan() {
        run("templateSend", opts("exchange", "ex", "routingKey", "rk", "modern", true));

        TraceRecord s = onlySpan("send");
        assertEquals("send", name(s.getMethodId()));
        assertEquals(Collections.singletonMap("[rabbitmq, send, ex, null, null]", 1L), series(SENT));
    }

    @Test
    public void anApplicationConsumerIsARootParentedToTheTemplatePublish() {
        Map<String, Object> r = run("roundTrip", opts("queue", "orders", "consumer", "app", "count", 1));

        assertEquals(1, r.get("received"));
        TraceRecord publish = onlySpan("send");
        TraceRecord root = onlySpan("process");
        assertEquals("handleDelivery", name(root.getMethodId()));
        assertEquals(ctx(publish).getSpanId(), ctx(root).getParentId());
        assertEquals("orders", attr(root, "messaging.destination.name"));
        assertEquals(1L, ((Number) attr(root, "messaging.rabbitmq.message.delivery_tag")).longValue());
        assertEquals("10.0.0.5", attr(root, "server.address"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, orders, null]", 1L), series(CONSUMED));
        assertEquals(Collections.singletonMap("[rabbitmq, process, orders, null]", 1L), series(PROCESS));
    }

    @Test
    public void aRawPublishGivesTheConsumerNoParent() {
        run("roundTrip", opts("queue", "raw", "consumer", "app", "count", 2, "raw", true));

        assertEquals(2, spans("send").size());
        for (TraceRecord root : spans("process")) {
            assertTrue(ctx(root) == null || ctx(root).getParentId() == 0L);
        }
        assertEquals(2, spans("process").size());
    }

    @Test
    public void aDeliverCallbackAdapterIsTraced() {
        Map<String, Object> r = run("roundTrip", opts("queue", "q", "consumer", "callback"));

        assertEquals(1, r.get("received"));
        TraceRecord root = onlySpan("process");
        assertTrue(name(root.getClassId()).startsWith("com.rabbitmq.client.impl.ChannelN$"));
    }

    @Test
    public void internalConsumersOfSpringAndRpcAreDropped() {
        Map<String, Object> smlc = run("roundTrip", opts("queue", "q", "consumer", "smlc"));
        Map<String, Object> rpc = run("roundTrip", opts("queue", "q", "consumer", "rpc"));

        assertEquals(1, smlc.get("received"));
        assertEquals(0, rpc.get("received"));
        assertEquals(0, spans("process").size());
        assertEquals(Collections.emptyMap(), series(CONSUMED));
        assertEquals(2, spans("send").size());
    }

    @Test
    public void aFailingConsumerIsAnErrorRoot() {
        try {
            run("roundTrip", opts("queue", "q", "consumer", "appFails"));
            fail("the consumer's exception must reach the caller");
        } catch (IllegalStateException e) {
            assertEquals("consumer failed", e.getMessage());
        }
        TraceRecord root = onlySpan("process");
        assertTrue(isError(root));
        assertEquals("java.lang.IllegalStateException", attr(root, "error.type"));
        assertFalse(isError(onlySpan("send")));
        assertNull(attr(root, "messaging.batch.message_count"));
    }
}
