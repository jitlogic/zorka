package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code RABBIT_STREAM_TEMPLATE_SEND}, {@code RABBIT_STREAM_SEND}, {@code RABBIT_STREAM_SETTLE_BEGIN} and
 * {@code RABBIT_STREAM_CONFIRMED} over the stream-client and spring-rabbit-stream fakes (acceptance items 3 and 4):
 * the publish Span, its context in the message, the settle Async Span a "netty" thread ends, and the metrics.
 */
public class RabbitStreamPublishUnitTest extends RabbitStreamTestBase {

    private static final String PRESET = "00-" + T + "-" + S + "-01";

    @Test
    public void aTemplateSendIsOnePublishSpanAndAnOpenSettleSpanUntilTheConfirmationEndsItOnAnotherThread() {
        final List<Object> openSettle = new ArrayList<Object>();
        final List<Object> openType = new ArrayList<Object>();
        final Map<String, Long> sentBefore = new TreeMap<String, Long>();
        Map<String, Object> r = publish(opts("path", "template", "stream", "orders", "messageId", "m", "beforeConfirm",
            (Consumer<List<Object>>) queued -> {
                for (Object msg : queued) {
                    openSettle.add(f.agent().getTracerLib().asyncSpanGet(msg, "messaging.operation.name"));
                    openType.add(f.agent().getTracerLib().asyncSpanGet(msg, "messaging.destination.name"));
                }
                sentBefore.putAll(series(SENT));
            }));

        assertEquals("the Async Span is open, keyed by the stream message", Collections.singletonList("settle"),
            openSettle);
        assertEquals(Collections.singletonList("orders"), openType);
        assertEquals("nothing counted before the confirmation", Collections.emptyMap(), sentBefore);
        assertEquals(Collections.emptyList(), r.get("thrown"));
        assertNotEquals(r.get("publishThread"), list(r, "confirmThreads").get(0));

        TraceRecord send = onlySpan("send");
        assertEquals("send", name(send.getMethodId()));
        assertEquals("PRODUCER", attr(send, "span.kind"));
        assertEquals("send", attr(send, "messaging.operation.name"));
        assertEquals("rabbitmq-stream", attr(send, "network.protocol.name"));
        assertNull(attr(send, "network.protocol.version"));
        assertEquals("orders", attr(send, "messaging.destination.name"));
        assertEquals("m-0", attr(send, "messaging.message.id"));
        assertFalse(isError(send));
        assertEquals("the Spring message's headers carry the context", traceparent(send),
            ((Map<?, ?>) list(r, "springHeaders").get(0)).get("traceparent"));
        assertEquals("and so does the stream message the converter built", traceparent(send),
            wire(r).get("traceparent"));

        TraceRecord settle = onlySpan("settle");
        assertEquals("rabbitmq-stream", attr(settle, "network.protocol.name"));
        assertEquals("settle", attr(settle, "messaging.operation.name"));
        assertEquals("orders", attr(settle, "messaging.destination.name"));
        assertFalse(isError(settle));
        assertEquals("a child of the publish Span", ctx(send).getSpanId(), ctx(settle).getParentId());

        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, null]", 1L), series(SENT));
        Map<String, Long> ops = series(OPERATION);
        assertEquals(Long.valueOf(1), ops.get("[rabbitmq, send, orders, null]"));
        assertEquals(Long.valueOf(1), ops.get("[rabbitmq, settle, orders, null]"));
        assertEquals(2, ops.size());
    }

    @Test
    public void aRejectedConfirmationEndsTheSettleSpanAsErrorWithTheCodeAsErrorType() {
        publish(opts("path", "template", "confirm", "fail", "code", 6));

        TraceRecord settle = onlySpan("settle");
        assertTrue(isError(settle));
        assertEquals("6", attr(settle, "error.type"));
        assertFalse("the publish Span itself returned normally", isError(onlySpan("send")));
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, 6]", 1L), series(SENT));
        assertEquals(Long.valueOf(1), series(OPERATION).get("[rabbitmq, settle, orders, null] 6"));
    }

    @Test
    public void aSecondStatusForAnEndedMessageChangesNothing() {
        publish(opts("path", "client", "extraStatus", true));

        assertEquals(1, spans("settle").size());
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, null]", 1L), series(SENT));
        assertEquals(Long.valueOf(1), series(OPERATION).get("[rabbitmq, settle, orders, null]"));
    }

    @Test
    public void aMessageThatWasNeverSentOpensNoSpanAndAStatusForItCountsNothing() {
        publish(opts("path", "client", "count", 0));
        app.call(APP_STREAM, "orphanStatus", opts());

        assertEquals(0, spans("settle").size());
        assertEquals(Collections.emptyMap(), series(SENT));
        assertEquals(Collections.emptyMap(), series(OPERATION));
    }

    @Test
    public void aPlainProducerSendIsAPublishSpanWithItsContextInTheEncodedProperties() {
        for (String codec : Arrays.asList("qpid", "simple")) {
            out.clear();
            Map<String, Object> r = publish(opts("path", "client", "codec", codec, "stream", "raw", "messageId", "m"));

            TraceRecord send = onlySpan("send");
            assertEquals(codec, "send", name(send.getMethodId()));
            assertEquals(codec, "PRODUCER", attr(send, "span.kind"));
            assertEquals(codec, "raw", attr(send, "messaging.destination.name"));
            assertEquals(codec, "m-0", attr(send, "messaging.message.id"));
            assertEquals(codec, traceparent(send), wire(r).get("traceparent"));
            assertEquals(codec, "0", wire(r).get("e2e_seq"));
            TraceRecord settle = onlySpan("settle");
            assertEquals(codec, ctx(send).getSpanId(), ctx(settle).getParentId());
            assertEquals(codec, "raw", attr(settle, "messaging.destination.name"));
        }
    }

    @Test
    public void aSuperStreamSendIsLabelledBySuperStreamAndItsSettleBySubPartition() {
        Map<String, Object> r = publish(opts("path", "super", "stream", "orders", "count", 2));

        List<TraceRecord> sends = spans("send");
        assertEquals(2, sends.size());
        assertEquals("orders", attr(sends.get(0), "messaging.destination.name"));
        List<TraceRecord> settles = spans("settle");
        assertEquals(2, settles.size());
        assertEquals("orders-0", attr(settles.get(0), "messaging.destination.name"));
        assertEquals("orders-1", attr(settles.get(1), "messaging.destination.name"));
        assertEquals(Arrays.asList(traceparent(sends.get(0)), traceparent(sends.get(1))), r.get("traceparents"));
        Map<String, Long> sent = series(SENT);
        assertEquals(Long.valueOf(1), sent.get("[rabbitmq, send, orders-0, null, null]"));
        assertEquals(Long.valueOf(1), sent.get("[rabbitmq, send, orders-1, null, null]"));
    }

    @Test
    public void anApplicationTraceparentIsKeptAndBecomesALink() {
        for (String path : Arrays.asList("template", "client")) {
            out.clear();
            Map<String, Object> r = publish(opts("path", path, "traceparent", PRESET));

            assertEquals(path, PRESET, wire(r).get("traceparent"));
            assertEquals(path, T + "-" + S, attr(onlySpan("send"), "zorka.links"));
        }
    }

    @Test
    public void aMessageBuiltWithoutApplicationPropertiesCarriesNoContextButIsTraced() {
        Map<String, Object> r = publish(opts("path", "client", "noProps", true));

        assertEquals(Collections.emptyMap(), wire(r));
        assertEquals(Collections.singletonList(null), r.get("traceparents"));
        assertEquals(1, spans("send").size());
        assertEquals(1, spans("settle").size());
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, null]", 1L), series(SENT));
    }

    @Test
    public void aSendThatThrowsEndsThePublishSpanWithTheExceptionAndOpensNoSettleSpan() {
        Map<String, Object> r = publish(opts("path", "client", "sendFails", true, "confirm", "none"));

        assertEquals(Collections.singletonList("java.lang.IllegalArgumentException"), r.get("thrown"));
        TraceRecord send = onlySpan("send");
        assertTrue(isError(send));
        assertEquals("java.lang.IllegalArgumentException", attr(send, "error.type"));
        assertEquals(0, spans("settle").size());
        assertEquals(Collections.emptyMap(), series(SENT));
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null] java.lang.IllegalArgumentException", 1L),
            series(OPERATION));
    }

    @Test
    public void aTemplateSendThatFailsThroughItsFutureEndsThePublishSpanAsErrorWithTheCause() {
        Map<String, Object> r = publish(opts("path", "template", "templateFails", true, "confirm", "none"));

        assertEquals("the template's own failure channel: nothing thrown", Collections.emptyList(), r.get("thrown"));
        TraceRecord send = onlySpan("send");
        assertTrue(isError(send));
        assertEquals("java.lang.IllegalStateException", attr(send, "error.type"));
        assertEquals(0, spans("settle").size());
        assertEquals(Collections.emptyMap(), series(SENT));
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null] java.lang.IllegalStateException", 1L),
            series(OPERATION));
    }

    @Test
    public void eachTemplateSendIsOnePublishSpanNotTwo() {
        publish(opts("path", "template", "count", 3));

        assertEquals("the inner Producer.send is guarded out", 3, spans("send").size());
        assertEquals(3, spans("settle").size());
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, null]", 3L), series(SENT));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Map<String, Object> r, String key) {
        return (List<Object>) r.get(key);
    }
}
