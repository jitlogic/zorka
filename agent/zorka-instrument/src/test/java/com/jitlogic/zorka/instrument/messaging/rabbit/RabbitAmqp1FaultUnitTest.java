package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.instrument.messaging.MessagingMetrics;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * Faults of the AMQP 1.0 Probes (acceptance item 6): the custom processors given nulls, throwing getters and values
 * of other types throw nothing, and an application whose message throws from {@code property}, {@code to} and
 * {@code messageId} gets its calls through unchanged.
 */
public class RabbitAmqp1FaultUnitTest extends RabbitTestBase {

    private static final String AMQP1 = "com.example.rabbitapp.RabbitAmqp1Scenarios";

    private final DynImpl dyn = new DynImpl(new ArrayList<String>()::add);

    /** An object whose {@code toString} and every getter throw. */
    public static class Hostile {
        public Object property(String name) {
            throw new IllegalStateException("hostile");
        }

        public String to() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("hostile");
        }
    }

    private static List<Object> faultyValues() {
        return Arrays.asList(null, "text", 42, new Hostile(), new Object(), TimeUnit.SECONDS, Collections.emptyMap());
    }

    private static void runAll(SpyProcessor p, String... fields) {
        for (Object v : faultyValues()) {
            for (Object w : faultyValues()) {
                Map<String, Object> rec = new HashMap<String, Object>();
                for (int i = 0; i < fields.length; i++) {
                    rec.put(fields[i], i % 2 == 0 ? v : w);
                }
                p.process(rec);
            }
        }
        p.process(new HashMap<String, Object>());
    }

    @SuppressWarnings("unchecked")
    @Test
    public void theCustomProcessorsThrowNothing() {
        runAll(RabbitAmqp1Probes.outcomeError(), RabbitAmqp1Probes.STATUS, RabbitAmqp1Probes.CAUSE);
        runAll(RabbitAmqp1Probes.firstSettle(dyn), RabbitFacts.THIS, RabbitAmqp1Probes.DISP);
        runAll(RabbitFacts.amqp1Publish(dyn), RabbitFacts.MSG, RabbitFacts.THIS);
        runAll(RabbitFacts.amqp1Delivery(dyn), RabbitFacts.CTX, RabbitFacts.MSG);
        runAll(RabbitDestinations.into(RabbitDestinations.Kind.AMQP1_PUBLISH), RabbitFacts.ADDRESS);
        runAll(RabbitDestinations.into(RabbitDestinations.Kind.AMQP1_CONSUMER), RabbitFacts.QUEUE);
        runAll(Amqp1Carrier.headersInto(new Amqp1Carrier(dyn), "MSG"), "MSG");
    }

    @Test
    public void theOutcomeOfUnexpectedValuesIsNoErrorOrTheCause() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitAmqp1Probes.STATUS, "ACCEPTED");
        RabbitAmqp1Probes.outcomeError().process(rec);
        assertNull("not the client's enum: no error", rec.get(RabbitAmqp1Probes.ERR));

        IllegalStateException cause = new IllegalStateException("x");
        rec.put(RabbitAmqp1Probes.STATUS, null);
        rec.put(RabbitAmqp1Probes.CAUSE, cause);
        RabbitAmqp1Probes.outcomeError().process(rec);
        assertSame(cause, rec.get(RabbitAmqp1Probes.ERR));
        assertEquals("java.lang.IllegalStateException", rec.get(Spy.ERROR_TYPE));
    }

    @Test
    public void aSettledContextOrAnUnknownDispositionStopsTheSettleChain() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitAmqp1Probes.DISP, TimeUnit.SECONDS);
        rec.put(RabbitFacts.THIS, new Object() {
            @SuppressWarnings("unused")
            private final AtomicBoolean settled = new AtomicBoolean(true);
        });
        assertNull(RabbitAmqp1Probes.firstSettle(dyn).process(rec));
        rec.put(RabbitFacts.THIS, null);
        assertEquals("seconds", RabbitAmqp1Probes.firstSettle(dyn).process(rec).get(RabbitAmqp1Probes.DISPOSITION));
        rec.put(RabbitAmqp1Probes.DISP, "requeued");
        assertNull(RabbitAmqp1Probes.firstSettle(dyn).process(rec));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void hostileMessagesLeaveThePublishAndTheHandlerUnchanged() {
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> pub = (Map<String, Object>) app.call(AMQP1, "publish",
            opts("address", "/queues/q", "hostile", true));
        Map<String, Object> con = (Map<String, Object>) app.call(AMQP1, "consume",
            opts("queue", "q", "handler", "spring", "hostile", true));

        assertEquals(Collections.emptyList(), pub.get("thrown"));
        assertEquals(1, pub.get("callbacks"));
        assertEquals(Boolean.TRUE, pub.get("sameContexts"));
        assertEquals("nothing written", Collections.emptyMap(), wire(pub));
        TraceRecord send = onlySpan("send");
        assertEquals("the publisher's address", "q", attr(send, "messaging.destination.name"));
        assertNull(attr(send, "messaging.message.id"));
        assertFalse(isError(send));

        assertEquals(1, con.get("delivered"));
        assertEquals("an empty body", Collections.singletonList(""), con.get("received"));
        TraceRecord root = onlySpan("process");
        assertEquals("q", attr(root, "messaging.destination.name"));
        assertEquals("accepted", attr(root, "messaging.amqp.disposition"));
        assertEquals(Collections.singletonMap("[rabbitmq, send, q, null, null]", 1L), series(SENT));
        assertEquals(Collections.singletonMap("[rabbitmq, process, q, null]", 1L), series(CONSUMED));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }

    @Test
    public void labelsAreBoundedForAmqp1Destinations() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.ADDRESS, "/queues/amq.rabbitmq.reply-to.g1h2");
        RabbitDestinations.into(RabbitDestinations.Kind.AMQP1_PUBLISH).process(rec);
        assertEquals("(temporary)", rec.get(MessagingMetrics.DESTINATION));
        assertEquals(Boolean.TRUE, rec.get(RabbitFacts.DEST_TEMP));
    }
}
