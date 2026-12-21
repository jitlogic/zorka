package com.jitlogic.zorka.instrument.messaging.kafka;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code REACTOR_KAFKA_RECORD} and {@code REACTOR_KAFKA_ACK} through the reactor-kafka fakes. */
public class ReactorKafkaProbesUnitTest extends KafkaTestBase {

    private static final String SCEN = "com.example.reactorkafkaapp.ReactorKafkaScenarios";
    private static final String PROCESS = "[kafka, process, orders, null]";

    private final String traceparent = "00-" + T + "-" + S + "-01";

    private int emit(long offset, String traceparent) {
        return (Integer) app.call(SCEN, "emit", TOPIC, 2, offset, traceparent);
    }

    private void acknowledge(int index) {
        app.call(SCEN, "acknowledge", index);
    }

    private void commit(int index) {
        assertEquals(true, app.call(SCEN, "commit", index));
    }

    @Test
    public void aRecordBeginsASpanAtConstructionAndAcknowledgeEndsIt() {
        int r = emit(7L, traceparent);

        assertTrue("no Span before the end", spans("process").isEmpty());
        acknowledge(r);

        TraceRecord span = onlySpan("process");
        assertEquals("messaging", name(span.getMarker().getTraceId()));
        assertEquals("kafka", attr(span, "messaging.system"));
        assertEquals("process", attr(span, "messaging.operation.type"));
        assertEquals("process", attr(span, "messaging.operation.name"));
        assertEquals(TOPIC, attr(span, "messaging.destination.name"));
        assertEquals("2", attr(span, "messaging.destination.partition.id"));
        assertEquals(7L, attr(span, "messaging.kafka.offset"));
        assertEquals("CONSUMER", attr(span, "span.kind"));
        assertNull("no consumer group", attr(span, "messaging.consumer.group.name"));
        assertFalse(isError(span));
        assertEquals(Collections.singletonMap(PROCESS, 1L), series("messaging.process.duration"));
    }

    @Test
    public void commitEndsTheSpanAtTheCallWithoutSubscribingTheMono() {
        commit(emit(3L, traceparent));

        assertEquals(3L, attr(onlySpan("process"), "messaging.kafka.offset"));
        assertEquals(Collections.singletonMap(PROCESS, 1L), series("messaging.process.duration"));
    }

    @Test
    public void theParentIsTheContextInTheRecordHeaders() {
        acknowledge(emit(1L, traceparent));

        TraceRecord span = onlySpan("process");
        assertEquals(T, ctx(span).getTraceIdHex());
        assertEquals(Long.parseUnsignedLong(S, 16), ctx(span).getParentId());
    }

    @Test
    public void withoutAHeaderTheSpanStartsANewTrace() {
        acknowledge(emit(1L, null));

        TraceRecord span = onlySpan("process");
        assertEquals(0L, ctx(span).getParentId());
        assertNotEquals(T, ctx(span).getTraceIdHex());
    }

    @Test
    public void anUnknownOffsetIsNotSetAsAttribute() {
        acknowledge(emit(-1L, null));

        assertNull(attr(onlySpan("process"), "messaging.kafka.offset"));
    }

    @Test
    public void aSecondAcknowledgeOrCommitEndsAndCountsNothing() {
        int r = emit(1L, traceparent);
        acknowledge(r);
        acknowledge(r);
        commit(r);

        assertEquals(1, spans("process").size());
        assertEquals(Collections.singletonMap(PROCESS, 1L), series("messaging.process.duration"));
    }

    @Test
    public void everyRecordIsItsOwnSpanAndCountsOnce() {
        int a = emit(1L, traceparent);
        int b = emit(2L, null);
        acknowledge(b);
        commit(a);

        assertEquals(2, spans("process").size());
        assertEquals(Collections.singletonMap(PROCESS, 2L), series("messaging.process.duration"));
    }

    @Test
    public void aRecordNeverAcknowledgedExpiresWithoutSpanOrMetric() throws Exception {
        long expired = AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED);
        restartWith("tracer.async.timeout", "1");
        int r = emit(1L, traceparent);
        Thread.sleep(20);
        acknowledge(r);

        assertEquals(expired + 1, AgentDiagnostics.get(AgentDiagnostics.ASYNC_EXPIRED));
        assertTrue(spans("process").isEmpty());
        assertTrue(series("messaging.process.duration").isEmpty());
    }

    @Test
    public void withoutTheTracerNeitherProbeIsRegistered() {
        restartWith("tracer", "no");
        acknowledge(emit(1L, traceparent));

        assertTrue(spans("process").isEmpty());
        assertTrue(series("messaging.process.duration").isEmpty());
    }
}
