package com.jitlogic.zorka.instrument.messaging.amqp;

import com.jitlogic.zorka.common.tracedata.TraceRecord;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** {@code PROTONJ2_SEND}, {@code PROTONJ2_SETTLED} and {@code PROTONJ2_LOCAL_SETTLE} through the fakes (AC 3). */
public class AmqpPublishUnitTest extends AmqpTestBase {

    private static final String SENT = "messaging.sent.count[amqp,send,orders]";
    private static final String SETTLE_CALLS = "messaging.client.calls[amqp,settle,orders]";
    private static final String SETTLE_ERRORS = "messaging.client.errors[amqp,settle,orders]";
    private static final String SEND_CALLS = "messaging.client.calls[amqp,send,orders]";

    @SuppressWarnings("unchecked")
    private static Object wire(Map<String, Object> r, String property) {
        return ((Map<String, Object>) r.get("wire")).get(property);
    }

    private TraceRecord settleChildOf(TraceRecord publish) {
        TraceRecord settle = only("settle");
        assertEquals(ctx(publish).getSpanId(), ctx(settle).getParentId());
        assertEquals(ctx(publish).getTraceIdHex(), ctx(settle).getTraceIdHex());
        return settle;
    }

    @Test
    public void aSendIsOnePublishSpanWhoseContextIsInTheMessageBeforeItIsEncoded() {
        Map<String, Object> r = run("publish", opts("messageId", "m-1"));

        TraceRecord publish = only("send");
        assertEquals("messaging", name(publish.getMarker().getTraceId()));
        assertEquals("send", attr(publish, "messaging.operation.type"));
        assertEquals("PRODUCER", attr(publish, "span.kind"));
        assertEquals("orders", attr(publish, "messaging.destination.name"));
        assertEquals("m-1", attr(publish, "messaging.message.id"));
        assertEquals("amqp", attr(publish, "network.protocol.name"));
        assertEquals("1.0", attr(publish, "network.protocol.version"));
        assertEquals("broker.local", attr(publish, "server.address"));
        assertEquals(5672, ((Number) attr(publish, "server.port")).intValue());
        assertFalse(isError(publish));
        assertEquals(traceparent(publish), wire(r, "traceparent"));
        assertEquals(1L, zabbix(SEND_CALLS));
        assertEquals("the settle Span stays open until the outcome", 0, spans("settle").size());
        assertEquals(0L, zabbix(SENT));
    }

    @Test
    public void anAcceptedOutcomeOnTheEventLoopEndsTheSettleSpanWithoutErrorAndCountsTheMessage() {
        run("publish", opts("remote", "ACCEPTED"));

        TraceRecord settle = settleChildOf(only("send"));
        assertEquals("accepted", attr(settle, "messaging.amqp.disposition"));
        assertEquals("settle", attr(settle, "messaging.operation.type"));
        assertEquals("orders", attr(settle, "messaging.destination.name"));
        assertFalse(isError(settle));
        assertNull(attr(settle, "error.type"));
        assertEquals(1L, zabbix(SENT));
        assertEquals(1L, zabbix(SETTLE_CALLS));
        assertEquals(0L, zabbix(SETTLE_ERRORS));
    }

    @Test
    public void aRejectedReleasedOrModifiedOutcomeIsAnErrorOfThatType() {
        String[] states = {"REJECTED", "RELEASED", "MODIFIED"};
        for (int i = 0; i < states.length; i++) {
            run("publish", opts("remote", states[i]));
            List<TraceRecord> settles = spans("settle");
            assertEquals(i + 1, settles.size());
            TraceRecord settle = settles.get(i);
            String type = states[i].toLowerCase();
            assertEquals(type, attr(settle, "messaging.amqp.disposition"));
            assertEquals(type, attr(settle, "error.type"));
            assertTrue(isError(settle));
        }
        assertEquals(3L, zabbix(SENT));
        assertEquals(3L, zabbix(SETTLE_CALLS));
        assertEquals(3L, zabbix(SETTLE_ERRORS));
    }

    @Test
    public void anUpdateThatDoesNotSettleEndsNothing() {
        run("publish", opts("remote", "UNSETTLED"));

        assertEquals(0, spans("settle").size());
        assertEquals(0L, zabbix(SENT));
    }

    /** The client queues the local settlement on its event loop; the fake runs that loop only after the return. */
    @Test
    public void theApplicationSettlingFirstEndsTheSettleSpanWithoutErrorAndALateOutcomeCountsNothingMore() {
        run("publish", opts("localSettle", true, "remote", "REJECTED"));

        TraceRecord settle = settleChildOf(only("send"));
        assertEquals("settled", attr(settle, "messaging.amqp.disposition"));
        assertFalse(isError(settle));
        assertEquals(1L, zabbix(SENT));
        assertEquals(1L, zabbix(SETTLE_CALLS));
        assertEquals(0L, zabbix(SETTLE_ERRORS));
    }

    @Test
    public void aLocalDispositionThatSettlesEndsTheSpanAsSettledAndOneThatDoesNotEndsNothing() {
        run("publish", opts("localDisposition", "RELEASED", "dispositionSettles", true));
        TraceRecord settle = only("settle");
        assertEquals("the local state reaches the delivery only later, on the event loop",
            "settled", attr(settle, "messaging.amqp.disposition"));
        assertFalse(isError(settle));
        assertEquals(1L, zabbix(SENT));

        run("publish", opts("localDisposition", "ACCEPTED", "dispositionSettles", false));
        assertEquals(1, spans("settle").size());
    }

    @Test
    public void aPresettledSendHasNoSettleSpanAndCountsTheMessageAtOnce() {
        Map<String, Object> r = run("publish", opts("presettled", true));

        assertEquals("ClientTracker", r.get("tracker"));
        assertEquals(Boolean.TRUE, r.get("settled"));
        TraceRecord publish = only("send");
        assertEquals("presettled", attr(publish, "messaging.amqp.disposition"));
        assertEquals(0, spans("settle").size());
        assertEquals(1L, zabbix(SENT));
        assertEquals(0L, zabbix(SETTLE_CALLS));
    }

    @Test
    public void anOutcomeBeforeSendReturnsStillGivesOneSettleSpanCountedOnce() {
        Map<String, Object> r = run("publish", opts("outcomeInSend", "ACCEPTED", "remote", "ACCEPTED"));

        assertEquals(Boolean.TRUE, r.get("remoteSettled"));
        TraceRecord settle = settleChildOf(only("send"));
        assertEquals("accepted", attr(settle, "messaging.amqp.disposition"));
        assertEquals(1L, zabbix(SENT));
        assertEquals(1L, zabbix(SETTLE_CALLS));
        assertEquals(1L, zabbix(SEND_CALLS));
        assertEquals(0L, zabbix("messaging.client.errors[amqp,send,orders]"));
    }

    @Test
    public void aTrySendWithoutCreditIsAPublishSpanWithoutSettleSpan() {
        Map<String, Object> r = run("publish", opts("trySend", true, "noCredit", true));

        assertNull(r.get("tracker"));
        only("send");
        assertEquals(0, spans("settle").size());
        assertEquals(0L, zabbix(SENT));
    }

    @Test
    public void theTwoArgumentFormsAreTracedToo() {
        run("publish", opts("annotations", true, "remote", "ACCEPTED"));
        run("publish", opts("annotations", true, "trySend", true, "remote", "ACCEPTED"));

        assertEquals(2, spans("send").size());
        assertEquals(2, spans("settle").size());
        assertEquals(2L, zabbix(SENT));
    }

    @Test
    public void aTraceparentTheApplicationSetIsKeptAndBecomesALink() {
        String preset = "00-" + T + "-" + S + "-01";
        Map<String, Object> r = run("publish", opts("traceparent", preset));

        assertEquals(preset, wire(r, "traceparent"));
        assertEquals(T + "-" + S, attr(only("send"), "zorka.links"));
    }

    @Test
    public void anAnonymousSenderTakesTheDestinationFromTheMessage() {
        run("publish", opts("anonymous", true, "to", "/queues/q", "remote", "ACCEPTED"));

        TraceRecord publish = only("send");
        assertEquals("q", attr(publish, "messaging.destination.name"));
        assertEquals(Boolean.TRUE, attr(publish, "messaging.destination.anonymous"));
        assertEquals(1L, zabbix("messaging.sent.count[amqp,send,q]"));
        assertEquals(1L, zabbix("messaging.client.calls[amqp,settle,q]"));
    }

    @Test
    public void aSendThatThrowsIsAnErrorSpanAndTheExceptionReachesTheCaller() {
        try {
            run("publish", opts("fails", true));
            fail("exception expected");
        } catch (IllegalStateException e) {
            assertEquals("connection lost", e.getCause().getMessage());
        }

        TraceRecord publish = only("send");
        assertTrue(isError(publish));
        assertEquals("org.apache.qpid.protonj2.client.exceptions.ClientException", attr(publish, "error.type"));
        assertEquals(0, spans("settle").size());
        assertEquals(1L, zabbix("messaging.client.errors[amqp,send,orders]"));
    }
}
