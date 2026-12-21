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

/** {@code SPRING_RABBIT_SEND}, {@code SPRING_RABBIT_DO_SEND} and {@code SPRING_RABBIT_TO_RABBIT} over the fakes. */
public class SpringRabbitPublishUnitTest extends RabbitTestBase {

    @Test
    public void aTemplateSendIsOnePublishSpanWithItsContextInTheMessage() {
        Map<String, Object> r = run("templateSend", opts("exchange", "ex", "routingKey", "rk", "messageId", "m-1",
            "correlationId", "c-1"));

        assertEquals(1, r.get("published"));
        TraceRecord s = onlySpan("send");
        assertEquals("messaging", name(s.getMarker().getTraceId()));
        assertEquals("send", attr(s, "messaging.operation.name"));
        assertEquals("PRODUCER", attr(s, "span.kind"));
        assertEquals("ex:rk", attr(s, "messaging.destination.name"));
        assertEquals("rk", attr(s, "messaging.rabbitmq.destination.routing_key"));
        assertEquals("amqp", attr(s, "network.protocol.name"));
        assertEquals("0.9.1", attr(s, "network.protocol.version"));
        assertEquals("m-1", attr(s, "messaging.message.id"));
        assertEquals("c-1", attr(s, "messaging.message.conversation_id"));
        assertEquals(5, ((Number) attr(s, "messaging.message.body.size")).intValue());
        assertEquals("10.0.0.5", attr(s, "server.address"));
        assertEquals(5672, ((Number) attr(s, "server.port")).intValue());
        assertEquals("conn-1", attr(s, "messaging.client.id"));
        assertNull(attr(s, "messaging.destination.temporary"));
        assertFalse(isError(s));
        assertEquals("a root send writes its own fresh context", traceparent(s), wire(r).get("traceparent"));
        assertEquals(Collections.singletonMap("[rabbitmq, send, ex, null]", 1L), series(OPERATION));
        assertEquals(Collections.singletonMap("[rabbitmq, send, ex, null, null]", 1L), series(SENT));
    }

    @Test
    public void nullArgumentsTakeTheTemplateDefaults() {
        run("templateSend", opts("templateExchange", "orders", "templateRoutingKey", "new", "via", "send1"));

        assertEquals("orders:new", attr(onlySpan("send"), "messaging.destination.name"));
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, null]", 1L), series(SENT));
    }

    @Test
    public void theDefaultExchangeIsNamedByTheQueueAndLabelledByIt() {
        run("templateSend", opts("exchange", "", "routingKey", "q"));

        assertEquals("q", attr(onlySpan("send"), "messaging.destination.name"));
        assertEquals(Collections.singletonMap("[rabbitmq, send, q, null, null]", 1L), series(SENT));
    }

    @Test
    public void aSendFailingBeforeDoSendIsOneErrorSpan() {
        try {
            run("templateSend", opts("exchange", "ex", "routingKey", "rk", "brokerDown", true));
            fail("the exception must reach the application");
        } catch (RuntimeException e) {
            assertEquals("org.springframework.amqp.AmqpConnectException", e.getClass().getName());
        }

        TraceRecord s = onlySpan("send");
        assertTrue(isError(s));
        assertEquals("org.springframework.amqp.AmqpConnectException", attr(s, "error.type"));
        assertEquals("ex:rk", attr(s, "messaging.destination.name"));
        assertEquals(Collections.singletonMap(
            "[rabbitmq, send, ex, null, org.springframework.amqp.AmqpConnectException]", 1L), series(SENT));
    }

    @Test
    public void anApplicationTraceparentIsKeptAndBecomesALink() {
        String preset = "00-" + T + "-" + S + "-01";
        Map<String, Object> r = run("templateSend", opts("exchange", "ex", "routingKey", "rk",
            "traceparent", preset));

        assertEquals(preset, wire(r).get("traceparent"));
        assertEquals(T + "-" + S, attr(onlySpan("send"), "zorka.links"));
    }

    @Test
    public void theRequestReplyPathThroughDoSendIsOneSpanToo() {
        Map<String, Object> r = run("templateSend", opts("exchange", "", "routingKey", "rpc", "via",
            "sendAndReceive"));

        TraceRecord s = onlySpan("send");
        assertEquals("rpc", attr(s, "messaging.destination.name"));
        assertEquals(traceparent(s), wire(r).get("traceparent"));
    }

    @Test
    public void theHeadersAreAttributesOfTheSendSpan() {
        // default tracer.min.method.time: the fast sendToRabbit call is not kept, the Span is
        Map<String, Object> r = run("templateSend", opts("exchange", "ex", "routingKey", "rk", "observation", true));

        TraceRecord s = onlySpan("send");
        assertEquals("yes", wire(r).get("observation"));
        assertEquals("yes", attr(s, "messaging.rabbitmq.message.header.observation"));
        assertEquals(traceparent(s), attr(s, "messaging.rabbitmq.message.header.traceparent"));
    }

    @Test
    public void theRequestReplyPathPutsTheHeadersOnItsSpanToo() {
        run("templateSend", opts("exchange", "", "routingKey", "rpc", "via", "sendAndReceive", "observation", true));

        assertEquals("yes", attr(onlySpan("send"), "messaging.rabbitmq.message.header.observation"));
    }

    @Test
    public void aTraceparentWrittenBeforePublishIsKeptAndBecomesALink() {
        // injection runs at sendToRabbit, after post-processors and the application's observation: at send entry
        // the header is not there yet, so an earlier injection would overwrite nothing and link nothing
        String preset = "00-" + T + "-" + S + "-01";
        Map<String, Object> r = run("templateSend", opts("exchange", "ex", "routingKey", "rk",
            "observationTraceparent", preset, "modern", true));

        TraceRecord s = onlySpan("send");
        assertEquals(preset, wire(r).get("traceparent"));
        assertEquals(T + "-" + S, attr(s, "zorka.links"));
    }
}
