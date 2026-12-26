package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.spy.TracerLib;
import com.jitlogic.zorka.core.spy.ltracer.AsyncTable;
import com.jitlogic.zorka.core.spy.ltracer.LTraceHandler;
import com.jitlogic.zorka.core.spy.ltracer.LTracer;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * {@code SPRING_RABBIT_CONFIRM_PENDING}, {@code SPRING_RABBIT_CONFIRM} and {@code SPRING_RABBIT_RETURN} over the fakes
 * (acceptance item 3): the confirm arrives on another thread, after the publish returned.
 */
public class SpringRabbitConfirmUnitTest extends RabbitTestBase {

    static final String CONFIRMS = "messaging.rabbitmq.confirms";
    static final String RETURNS = "messaging.rabbitmq.returns";
    static final String SCENARIOS = "com.example.rabbitapp.RabbitConfirmScenarios";
    private static final long MS = 1000000L;

    private boolean tracer = true;

    @Override
    protected InstrumentFixture.Builder fixture() {
        return super.fixture().tracer(tracer);
    }

    @Before
    public void resetHolder() {
        SpringRabbitConfirmProbes.reset();
    }

    protected void restart() {
        stopAgent();
        out.clear();
        startAgent();
    }

    @SuppressWarnings("unchecked")
    protected Map<String, Object> confirm(Object... kv) {
        return (Map<String, Object>) app.call(SCENARIOS, "confirm", opts(kv));
    }

    @Test
    public void anAckOnTheConnectionThreadEndsASettleSpanUnderThePublishSpan() {
        Map<String, Object> r = confirm("exchange", "ex", "routingKey", "rk", "confirmCallback", true);

        assertEquals(1, r.get("acks"));
        assertEquals(1, r.get("callbacks"));
        assertEquals(0, r.get("pending"));
        TraceRecord publish = onlySpan("send");
        TraceRecord settle = onlySpan("settle");
        assertEquals(ctx(publish).getTraceIdHex(), ctx(settle).getTraceIdHex());
        assertEquals(ctx(publish).getSpanId(), ctx(settle).getParentId());
        assertEquals("the receiver's parent is the publish Span too", traceparent(publish),
            wire(r).get("traceparent"));
        assertEquals("messaging", name(settle.getMarker().getTraceId()));
        assertEquals("ack", attr(settle, "messaging.operation.name"));
        assertEquals("ex:rk", attr(settle, "messaging.destination.name"));
        assertEquals("amqp", attr(settle, "network.protocol.name"));
        assertEquals("0.9.1", attr(settle, "network.protocol.version"));
        assertNull(attr(settle, "messaging.rabbitmq.message.returned"));
        assertNull(attr(settle, "error.type"));
        assertFalse(isError(settle));
        assertEquals(Collections.singletonMap("[ack]", 1L), series(CONFIRMS));
        assertTrue(series(RETURNS).isEmpty());
        assertEquals("one publish Span", Collections.singletonMap("[rabbitmq, send, ex, null, null]", 1L),
            series(SENT));
    }

    /**
     * Publishes with an ack inside an enclosing Span whose upstream context carries {@code tracestate} and baggage
     * (as a server Span continuing a request): the publish Span's context, named early by the settle Async Span,
     * keeps them, so the message carries them as a publish without confirms would.
     */
    private Map<String, Object> confirmUnderAnUpstreamContext(int mode) {
        LTraceHandler th = ((LTracer) f.agent().getTracer()).getLtHandler();
        th.traceEnter(1, 1L);
        th.traceBegin(f.symbols().symbolId("HTTP"), 1L, 0);
        DTraceContext upstream = new DTraceContext(0x0af7651916cd43ddL, 0x8448eb211c80319cL, 0x1111111111111111L,
            0x2222222222222222L, 1L, mode | TracerLib.F_SAMPLE | TracerLib.DFK_SERVER);
        upstream.setTraceState("vendor=abc");
        upstream.getBaggage().put("tenant", "t1");
        th.setDTraceState(upstream);
        try {
            return confirm("exchange", "ex", "routingKey", "rk");
        } finally {
            th.traceReturn(2L);
        }
    }

    @Test
    public void anAckUnderAnUpstreamContextKeepsItsTraceStateOnTheWire() {
        Map<String, Object> r = confirmUnderAnUpstreamContext(TracerLib.DFM_W3C);

        assertEquals(1, r.get("acks"));
        TraceRecord publish = onlySpan("send");
        TraceRecord settle = onlySpan("settle");
        assertEquals(T, ctx(publish).getTraceIdHex());
        assertEquals(0x2222222222222222L, ctx(publish).getParentId());
        assertEquals(ctx(publish).getSpanId(), ctx(settle).getParentId());
        assertEquals(traceparent(publish), wire(r).get("traceparent"));
        assertEquals("vendor=abc", String.valueOf(wire(r).get("tracestate")));
    }

    @Test
    public void anAckUnderAnUpstreamJaegerContextKeepsItsBaggageOnTheWire() {
        Map<String, Object> r = confirmUnderAnUpstreamContext(TracerLib.DJM_JAEGER);

        assertEquals(1, r.get("acks"));
        TraceRecord publish = onlySpan("send");
        assertEquals(ctx(publish).getSpanId(), ctx(onlySpan("settle")).getParentId());
        assertNotNull(wire(r).get("uber-trace-id"));
        assertEquals("t1", String.valueOf(wire(r).get("uberctx-tenant")));
    }

    @Test
    public void aListenerWithoutConfirmCallbackGivesTheSame() {
        Map<String, Object> r = confirm("exchange", "", "routingKey", "orders", "count", 3);

        assertEquals(3, r.get("acks"));
        assertEquals(0, r.get("callbacks"));
        List<TraceRecord> settles = spans("settle");
        assertEquals(3, settles.size());
        List<TraceRecord> publishes = spans("send");
        assertEquals(3, publishes.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(ctx(publishes.get(i)).getSpanId(), ctx(settles.get(i)).getParentId());
            assertEquals("orders", attr(settles.get(i), "messaging.destination.name"));
            assertEquals("ack", attr(settles.get(i), "messaging.operation.name"));
        }
        assertEquals(Collections.singletonMap("[ack]", 3L), series(CONFIRMS));
    }

    @Test
    public void aNackWithACauseIsAnErrorSpan() {
        Map<String, Object> r = confirm("routingKey", "q", "outcome", "nack", "cause", "channel closed");

        assertEquals(1, r.get("nacks"));
        TraceRecord settle = onlySpan("settle");
        assertTrue(isError(settle));
        assertEquals("nack", attr(settle, "messaging.operation.name"));
        assertEquals("channel closed", attr(settle, "messaging.rabbitmq.confirm.cause"));
        assertEquals("nack", attr(settle, "error.type"));
        assertEquals(Collections.singletonMap("[nack]", 1L), series(CONFIRMS));
    }

    @Test
    public void aNackWithoutCauseIsAnErrorSpanToo() {
        confirm("routingKey", "q", "outcome", "nack");

        TraceRecord settle = onlySpan("settle");
        assertTrue(isError(settle));
        assertNull(attr(settle, "messaging.rabbitmq.confirm.cause"));
        assertEquals(Collections.singletonMap("[nack]", 1L), series(CONFIRMS));
    }

    @Test
    public void aReturnedMessageIsAckedAndMarkedReturnedAndCounted() {
        Map<String, Object> r = confirm("exchange", "", "routingKey", "nowhere", "outcome", "returned");

        assertEquals(1, r.get("returned"));
        assertEquals(1, r.get("returns"));
        assertEquals(1, r.get("acks"));
        TraceRecord settle = onlySpan("settle");
        assertEquals("ack", attr(settle, "messaging.operation.name"));
        assertEquals(Boolean.TRUE, attr(settle, "messaging.rabbitmq.message.returned"));
        assertEquals(312, ((Number) attr(settle, "messaging.rabbitmq.message.return_code")).intValue());
        assertFalse(isError(settle));
        assertEquals("labelled by the routing key", Collections.singletonMap("[nowhere]", 1L), series(RETURNS));
        assertEquals(Collections.singletonMap("[ack]", 1L), series(CONFIRMS));
    }

    @Test
    public void aReturnToAnExchangeIsLabelledByTheExchange() {
        confirm("exchange", "orders", "routingKey", "id-42", "outcome", "returned");

        assertEquals(Collections.singletonMap("[orders]", 1L), series(RETURNS));
    }

    @Test
    public void aPendingConfirmNeverConfirmedExpiresWithoutSpanOrCount() throws Exception {
        // the test's own clock: on the real one a short timeout also expires the second confirm during its begin
        AtomicLong clock = new AtomicLong();
        AsyncTable table = new AsyncTable(10, 1000 * MS, clock::get);
        ((LTracer) f.agent().getTracer()).setAsyncTable(table);
        long expired = AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED);
        Map<String, Object> a = confirm("routingKey", "a", "outcome", "none");
        assertEquals(1, a.get("pending"));
        clock.addAndGet(1001 * MS);
        confirm("routingKey", "b", "outcome", "none");

        assertEquals("the next pending confirm swept the first", expired + 1,
            AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED));
        assertEquals("the second is still open", 1, table.size());
        // reading it here keeps the first confirm reachable: a collected one leaves the table without expiring
        Object channel = a.get("channel");
        assertEquals(1, ((List<?>) channel.getClass().getMethod("pendingSeqs").invoke(channel)).size());
        assertTrue(spans("settle").isEmpty());
        assertTrue(series(CONFIRMS).isEmpty());
        assertEquals(2, spans("send").size());
    }

    @Test
    public void aPendingConfirmOutsideATemplatePublishHasNoDestination() {
        SpringRabbitConfirmProbes.reset();
        confirm("routingKey", "q", "pendingOnly", true);

        TraceRecord settle = onlySpan("settle");
        assertEquals("ack", attr(settle, "messaging.operation.name"));
        assertNull(attr(settle, "messaging.destination.name"));
        assertEquals(Collections.singletonMap("[ack]", 1L), series(CONFIRMS));
    }

    @Test
    public void withoutTheTracerTheCountersStillMove() {
        tracer = false;
        restart();
        Map<String, Object> r = confirm("routingKey", "q", "outcome", "returned");

        assertEquals(1, r.get("acks"));
        assertTrue(spans("settle").isEmpty());
        assertNull("no holder without the tracer", SpringRabbitConfirmProbes.current());
        assertEquals(Collections.singletonMap("[ack]", 1L), series(CONFIRMS));
        assertEquals(Collections.singletonMap("[q]", 1L), series(RETURNS));
    }
}
