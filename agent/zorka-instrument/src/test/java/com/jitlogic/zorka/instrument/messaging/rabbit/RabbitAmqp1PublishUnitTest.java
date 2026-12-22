package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code RABBIT_AMQP1_PUBLISH} and {@code RABBIT_AMQP1_OUTCOME} over the AMQP 1.0 client fakes (acceptance item 3):
 * the publish Async Span keyed by the message, its context in the message, and its end on the client's executor.
 */
public class RabbitAmqp1PublishUnitTest extends RabbitTestBase {

    private static final String AMQP1 = "com.example.rabbitapp.RabbitAmqp1Scenarios";
    private static final String PRESET = "00-" + T + "-" + S + "-01";

    @SuppressWarnings("unchecked")
    private Map<String, Object> publish(Map<String, Object> opts) {
        return (Map<String, Object>) app.call(AMQP1, "publish", opts);
    }

    @SuppressWarnings("unchecked")
    private static List<String> list(Map<String, Object> r, String key) {
        return (List<String>) r.get(key);
    }

    @Test
    public void aPublishIsAnOpenAsyncSpanUntilTheOutcomeEndsItOnAnotherThread() {
        final int[] openSends = {-1};
        final Map<String, Long> sentBefore = new java.util.TreeMap<String, Long>();
        Map<String, Object> r = publish(opts("address", "/queues/orders", "messageId", "m", "beforeOutcomes",
            (Runnable) () -> {
                openSends[0] = spans("send").size();
                sentBefore.putAll(series(SENT));
            }));

        assertEquals("the Async Span is open until the outcome", 0, openSends[0]);
        assertEquals(Collections.emptyMap(), sentBefore);
        assertEquals(1, r.get("callbacks"));
        assertEquals(Boolean.TRUE, r.get("sameContexts"));
        assertNotEquals(r.get("publishThread"), list(r, "callbackThreads").get(0));

        TraceRecord s = onlySpan("send");
        assertEquals("publish", name(s.getMethodId()));
        assertEquals("PRODUCER", attr(s, "span.kind"));
        assertEquals("send", attr(s, "messaging.operation.name"));
        assertEquals("amqp", attr(s, "network.protocol.name"));
        assertEquals("1.0", attr(s, "network.protocol.version"));
        assertEquals("orders", attr(s, "messaging.destination.name"));
        assertEquals("m-0", attr(s, "messaging.message.id"));
        assertNull(attr(s, "messaging.destination.anonymous"));
        assertFalse(isError(s));
        assertEquals(traceparent(s), wire(r).get("traceparent"));
        assertEquals(traceparent(s), list(r, "traceparents").get(0));
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, null]", 1L), series(SENT));
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null]", 1L), series(OPERATION));
    }

    @Test
    public void rejectedAndReleasedEndTheSpanWithTheStatusAsErrorType() {
        Map<String, Object> rejected = publish(opts("address", "/queues/q", "outcome", "REJECTED"));
        Map<String, Object> released = publish(opts("address", "/queues/q", "outcome", "RELEASED"));

        assertEquals(1, rejected.get("callbacks"));
        assertEquals(Boolean.TRUE, rejected.get("sameContexts"));
        assertEquals(1, released.get("callbacks"));
        assertEquals(Boolean.TRUE, released.get("sameContexts"));
        List<TraceRecord> sends = spans("send");
        assertEquals(2, sends.size());
        assertTrue(isError(sends.get(0)));
        assertEquals("rejected", attr(sends.get(0), "error.type"));
        assertTrue(isError(sends.get(1)));
        assertEquals("released", attr(sends.get(1), "error.type"));
        Map<String, Long> sent = series(SENT);
        assertEquals(Long.valueOf(1), sent.get("[rabbitmq, send, q, null, rejected]"));
        assertEquals(Long.valueOf(1), sent.get("[rabbitmq, send, q, null, released]"));
        assertEquals(Long.valueOf(1), series(OPERATION).get("[rabbitmq, send, q, null] rejected"));
    }

    @Test
    public void aFailedSendIsRejectedWithItsCauseAsErrorType() {
        Map<String, Object> r = publish(opts("address", "/queues/q", "failure", true));

        assertEquals(1, r.get("callbacks"));
        assertEquals(Boolean.TRUE, r.get("sameContexts"));
        TraceRecord s = onlySpan("send");
        assertTrue(isError(s));
        assertEquals("java.lang.IllegalStateException", attr(s, "error.type"));
        assertEquals(Collections.singletonMap("[rabbitmq, send, q, null, java.lang.IllegalStateException]", 1L),
            series(SENT));
    }

    @Test
    public void aPublishThatThrowsEndsTheSpanWithTheExceptionAndNoCallback() {
        Map<String, Object> r = publish(opts("address", "/queues/q", "sendFails", true));

        assertEquals(Collections.singletonList("java.lang.IllegalArgumentException"), list(r, "thrown"));
        assertEquals(0, r.get("callbacks"));
        TraceRecord s = onlySpan("send");
        assertTrue(isError(s));
        assertEquals("java.lang.IllegalArgumentException", attr(s, "error.type"));
        assertEquals(Collections.singletonMap("[rabbitmq, send, q, null, java.lang.IllegalArgumentException]", 1L),
            series(SENT));
        assertEquals(Collections.singletonMap("[rabbitmq, send, q, null] java.lang.IllegalArgumentException", 1L),
            series(OPERATION));
    }

    @Test
    public void anApplicationTraceparentIsKeptAndBecomesALink() {
        Map<String, Object> r = publish(opts("address", "/queues/q", "traceparent", PRESET));

        assertEquals(PRESET, wire(r).get("traceparent"));
        assertEquals(PRESET, list(r, "traceparents").get(0));
        assertEquals(T + "-" + S, attr(onlySpan("send"), "zorka.links"));
    }

    @Test
    public void theMessageAddressWinsAndAnExchangeAddressGivesTheRoutingKey() {
        publish(opts("address", "/queues/fallback", "to", "/exchanges/ex/rk"));
        publish(opts("to", "/queues/client.gen-1"));
        publish(opts("address", "/queues/fallback"));

        List<TraceRecord> sends = spans("send");
        assertEquals(3, sends.size());
        assertEquals("ex", attr(sends.get(0), "messaging.destination.name"));
        assertEquals("rk", attr(sends.get(0), "messaging.rabbitmq.destination.routing_key"));
        assertEquals("client.gen-1", attr(sends.get(1), "messaging.destination.name"));
        assertEquals(Boolean.TRUE, attr(sends.get(1), "messaging.destination.anonymous"));
        assertEquals("fallback", attr(sends.get(2), "messaging.destination.name"));
        Map<String, Long> sent = series(SENT);
        assertEquals(Long.valueOf(1), sent.get("[rabbitmq, send, ex, null, null]"));
        assertEquals(Long.valueOf(1), sent.get("[rabbitmq, send, (temporary), null, null]"));
        assertEquals(Long.valueOf(1), sent.get("[rabbitmq, send, fallback, null, null]"));
    }

    @Test
    public void aMessagePublishedTwiceWhileOpenIsOneSpanAndCountedOnce() {
        // Holds the outcomes until both publishes are done: else an outcome may end the Span before the second publish.
        Map<String, Object> r = publish(opts("address", "/queues/q", "count", 2, "sameMessage", true,
            "beforeOutcomes", (Runnable) () -> { }));

        assertEquals(2, r.get("callbacks"));
        assertEquals(Boolean.TRUE, r.get("sameContexts"));
        assertEquals(1, spans("send").size());
        assertEquals(Collections.singletonMap("[rabbitmq, send, q, null, null]", 1L), series(SENT));
        assertEquals(Arrays.asList(traceparent(onlySpan("send")), traceparent(onlySpan("send"))),
            list(r, "traceparents"));
    }
}
