package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.instrument.test.support.SpanContexts;
import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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

    /**
     * Runs {@code publish} inside an {@code HTTP} Span whose context the input processor makes from the header given,
     * as a server Span continuing a request.
     *
     * @param addFlags flags of the input processor
     * @return the context of the enclosing Span
     */
    private DTraceContext belowARequest(String header, String value, int addFlags, Runnable publish) {
        LTraceHandler th = ((LTracer) f.agent().getTracer()).getLtHandler();
        th.traceEnter(1, 1L);
        th.traceBegin(f.symbols().symbolId("HTTP"), 1L, 0);
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(header, value);
        f.agent().getTracerLib().dtraceInput(TracerLib.DFM_W3C, addFlags).process(rec);
        try {
            publish.run();
        } finally {
            th.traceReturn(2L);
        }
        return (DTraceContext) rec.get("DTRACE");
    }

    /** @return the trace context headers of the message the broker got after a send below a {@code b3} request */
    private Map<String, Object> contextHeadersBelowB3(String b3, int addFlags) {
        final Map<String, Object> ret = new LinkedHashMap<String, Object>();
        belowARequest("b3", b3, addFlags, () -> {
            Map<String, Object> r = run("templateSend", opts("exchange", "ex", "routingKey", "rk"));
            assertEquals(1, r.get("published"));
            for (Map.Entry<String, Object> e : wire(r).entrySet()) {
                String k = e.getKey();
                if (k.equals("b3") || k.startsWith("x-b3-") || k.startsWith("uber") || k.startsWith("trace")) {
                    ret.put(k, String.valueOf(e.getValue()));
                }
            }
        });
        return ret;
    }

    @Test
    public void belowADroppedRequestOfTheSingleB3HeaderTheMessageSaysDropToo() {
        assertEquals(Collections.singletonMap("b3", "0"), contextHeadersBelowB3("0",
            TracerLib.DFK_SERVER | TracerLib.DFM_ZIPKIN | TracerLib.F_B3_HDR));
    }

    @Test
    public void belowABareB3DropReadWithoutAModeNoContextIsWritten() {
        assertEquals(Collections.emptyMap(), contextHeadersBelowB3("0", TracerLib.DFK_SERVER));
    }

    @Test
    public void belowADroppedB3RequestWithIdsTheMessageSaysDrop() {
        assertEquals(Collections.singletonMap("b3", "0"),
            contextHeadersBelowB3(T + "-" + S + "-0", TracerLib.DFK_SERVER));
    }

    /** Runs a send that must fail with the exception given. */
    private void failingSend(String exception, Object... options) {
        try {
            run("templateSend", opts(options));
            fail("the exception must reach the application");
        } catch (RuntimeException e) {
            assertEquals(exception, e.getClass().getName());
        }
    }

    /** As {@link #failingSend}, inside a request that came with a {@code traceparent}. */
    private DTraceContext failingSendBelowARequest(String exception, Object... options) {
        return belowARequest("traceparent", "00-" + T + "-" + S + "-01", TracerLib.DFK_SERVER,
            () -> failingSend(exception, options));
    }

    private void assertFailedProducerChild(DTraceContext request, String exception) {
        TraceRecord s = onlySpan("send");
        SpanContexts.assertChild(request, ctx(s));
        assertEquals(TracerLib.DFK_PRODUCER, ctx(s).getFlags() & TracerLib.DFK_MASK);
        assertEquals("PRODUCER", attr(s, "span.kind"));
        assertTrue(isError(s));
        assertEquals(exception, attr(s, "error.type"));
    }

    @Test
    public void aSendFailingForABrokerDownStaysInTheTraceOfTheRequest() {
        String exception = "org.springframework.amqp.AmqpConnectException";

        DTraceContext request = failingSendBelowARequest(exception,
            "exchange", "ex", "routingKey", "rk", "brokerDown", true);

        assertFailedProducerChild(request, exception);
    }

    /** Both publish Probes: {@code send}, and {@code doSend} of the request/reply path. */
    @Test
    public void aPublishFailingBeforeSendToRabbitStaysInTheTraceOfTheRequest() {
        for (String via : new String[]{"send", "sendAndReceive"}) {
            out.clear();

            DTraceContext request = failingSendBelowARequest("java.lang.IllegalStateException",
                "exchange", "ex", "routingKey", "rk", "via", via, "beforePublishFails", true);

            assertFailedProducerChild(request, "java.lang.IllegalStateException");
        }
    }

    /**
     * The publish fails in {@code basicPublish}, after {@code sendToRabbit} wrote the Span's context into the message:
     * the error Span keeps that context, so its span id is the one the message carried.
     */
    @Test
    public void aPublishFailingInBasicPublishKeepsTheContextWrittenIntoTheMessage() {
        for (String via : new String[]{"send", "sendAndReceive"}) {
            out.clear();

            DTraceContext request = failingSendBelowARequest("java.lang.IllegalStateException",
                "exchange", "ex", "routingKey", "rk", "via", via, "publishFails", true);

            assertFailedProducerChild(request, "java.lang.IllegalStateException");
            TraceRecord s = onlySpan("send");
            assertEquals(traceparent(s), attr(s, "messaging.rabbitmq.message.header.traceparent"));
        }
    }

    @Test
    public void aFailedSendOutsideAnySpanIsARootWithAContext() {
        failingSend("org.springframework.amqp.AmqpConnectException",
            "exchange", "ex", "routingKey", "rk", "brokerDown", true);

        DTraceContext c = ctx(onlySpan("send"));
        assertNotNull(c);
        assertEquals(0, c.getParentId());
    }

    @Test
    public void withoutDistributedTracingAFailedSendHasNoContext() {
        restartWith("tracer.distributed", "no");

        failingSend("org.springframework.amqp.AmqpConnectException",
            "exchange", "ex", "routingKey", "rk", "brokerDown", true);

        TraceRecord s = onlySpan("send");
        assertNull(ctx(s));
        assertEquals("PRODUCER", attr(s, "span.kind"));
    }
}
