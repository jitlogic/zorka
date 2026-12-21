package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.TraceRecord;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.rabbitmq.stream.Message;
import com.rabbitmq.stream.Properties;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

/**
 * Faults of the stream Probes (acceptance item 6): {@link StreamCarrier} and every custom processor given nulls,
 * throwing getters and values of other types throw nothing, and an application whose messages throw from every
 * getter gets its sends and deliveries through unchanged.
 */
public class RabbitStreamFaultUnitTest extends RabbitStreamTestBase {

    private final DynImpl dyn = new DynImpl(new ArrayList<String>()::add);

    /** An object whose {@code toString} and every getter throw. */
    public static class Hostile {
        public Object getApplicationProperties() {
            throw new IllegalStateException("hostile");
        }

        public Object getProperties() {
            throw new IllegalStateException("hostile");
        }

        public Object getMessageProperties() {
            throw new IllegalStateException("hostile");
        }

        public Object getValue() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String toString() {
            throw new IllegalStateException("hostile");
        }
    }

    /** A stream message whose proton stand-in answers with things that are no maps; its own map is read-only. */
    public static class OddMessage implements Message {
        private final Object message;

        public OddMessage(Object message) {
            this.message = message;
        }

        @Override
        public Properties getProperties() {
            return null;
        }

        @Override
        public Map<String, Object> getApplicationProperties() {
            return Collections.<String, Object>unmodifiableMap(new HashMap<String, Object>());
        }

        @Override
        public byte[] getBodyAsBinary() {
            return null;
        }
    }

    /** What the proton stand-in's {@code getApplicationProperties()} may answer. */
    public static class OddProton {
        private final Object props;

        public OddProton(Object props) {
            this.props = props;
        }

        public Object getApplicationProperties() {
            return props;
        }
    }

    public static class OddProps {
        public Object getValue() {
            return "not a map";
        }
    }

    private static List<Object> faultyValues() {
        return Arrays.asList(null, "text", 42, new Hostile(), new Object(), TimeUnit.SECONDS, Collections.emptyMap(),
            Collections.emptyList(), (short) 6, Boolean.TRUE, Boolean.FALSE);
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

    @Test
    public void theCustomProcessorsThrowNothing() {
        runAll(RabbitStreamProbes.templateFacts(dyn), RabbitFacts.THIS, RabbitFacts.MSG);
        runAll(RabbitStreamProbes.producerFacts(dyn), RabbitFacts.THIS, RabbitFacts.MSG);
        runAll(RabbitStreamProbes.messageFacts(dyn), RabbitFacts.MSG);
        runAll(RabbitStreamProbes.producerStream(dyn), RabbitFacts.THIS);
        runAll(RabbitStreamProbes.trackerStream(dyn), RabbitFacts.THIS, RabbitStreamProbes.SUB);
        runAll(RabbitStreamProbes.destination(), RabbitStreamProbes.STREAM);
        runAll(RabbitStreamProbes.outcome(), RabbitStreamProbes.OK, RabbitStreamProbes.CODE);
        runAll(RabbitStreamProbes.firstBegin(), RabbitStreamProbes.OPEN);
        runAll(RabbitStreamProbes.failedFuture(f.agent().getSpyLib()), RabbitStreamProbes.RET);
        runAll(StreamCarrier.headersInto(new StreamCarrier(dyn), "MSG"), "MSG");
    }

    @Test
    public void theCarrierThrowsNothingForAnythingAndWritesIntoNothingUnexpected() {
        StreamCarrier carrier = new StreamCarrier(dyn);
        for (Object v : faultyValues()) {
            assertNull(carrier.get(v, "traceparent"));
            carrier.set(v, "traceparent", "x");
        }
        Message odd = new OddMessage(new OddProton(new OddProps()));
        assertNull(carrier.get(odd, "traceparent"));
        carrier.set(odd, "traceparent", "x");
        carrier.set(new OddMessage(new OddProton("not a proton props")), "traceparent", "x");
        carrier.set(new OddMessage(null), "traceparent", "x");
        carrier.set(new OddMessage(new Hostile()), "traceparent", "x");
        assertNull(carrier.get(new OddMessage(null), null));
        carrier.set(new OddMessage(null), null, null);
    }

    @Test
    public void theOutcomeIsAnErrorOnlyForAnUnconfirmedMessage() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitStreamProbes.OK, Boolean.TRUE);
        rec.put(RabbitStreamProbes.CODE, (short) 1);
        RabbitStreamProbes.outcome().process(rec);
        assertNull(rec.get(RabbitStreamProbes.ERR));
        assertNull(rec.get(Spy.ERROR_TYPE));

        rec.put(RabbitStreamProbes.OK, Boolean.FALSE);
        rec.put(RabbitStreamProbes.CODE, (short) 6);
        RabbitStreamProbes.outcome().process(rec);
        assertEquals(Boolean.TRUE, rec.get(RabbitStreamProbes.ERR));
        assertEquals("6", rec.get(Spy.ERROR_TYPE));

        rec.put(RabbitStreamProbes.CODE, null);
        RabbitStreamProbes.outcome().process(rec);
        assertEquals(Boolean.TRUE, rec.get(RabbitStreamProbes.ERR));
        assertNull("no code, no error type", rec.get(Spy.ERROR_TYPE));

        rec.put(RabbitStreamProbes.OK, "yes");
        RabbitStreamProbes.outcome().process(rec);
        assertNull("not a boolean: no error", rec.get(RabbitStreamProbes.ERR));
    }

    @Test
    public void onlyAFailedFutureIsAnError() {
        Spy spy = f.agent().getSpyLib();
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitStreamProbes.RET, CompletableFuture.completedFuture(Boolean.FALSE));
        RabbitStreamProbes.failedFuture(spy).process(rec);
        assertNull("a future that completed normally, even with false", rec.get(Spy.ERROR_TYPE));

        rec.put(RabbitStreamProbes.RET, new CompletableFuture<Boolean>());
        RabbitStreamProbes.failedFuture(spy).process(rec);
        assertNull("an open future", rec.get(Spy.ERROR_TYPE));

        CompletableFuture<Boolean> failed = new CompletableFuture<Boolean>();
        failed.completeExceptionally(new CompletionException(new IllegalStateException("x")));
        rec.put(RabbitStreamProbes.RET, failed);
        RabbitStreamProbes.failedFuture(spy).process(rec);
        assertEquals("the cause of a CompletionException", "java.lang.IllegalStateException",
            rec.get(Spy.ERROR_TYPE));

        CompletableFuture<Boolean> cancelled = new CompletableFuture<Boolean>();
        cancelled.cancel(true);
        rec.put(RabbitStreamProbes.RET, cancelled);
        RabbitStreamProbes.failedFuture(spy).process(rec);
        assertEquals("java.util.concurrent.CancellationException", rec.get(Spy.ERROR_TYPE));
    }

    @Test
    public void anOpenAsyncSpanStopsTheSettleBeginChain() {
        Map<String, Object> rec = new HashMap<String, Object>();
        assertEquals(rec, RabbitStreamProbes.firstBegin().process(rec));
        rec.put(RabbitStreamProbes.OPEN, "settle");
        assertNull(RabbitStreamProbes.firstBegin().process(rec));
    }

    @SuppressWarnings("unchecked")
    @Test
    public void hostileMessagesLeaveTheSendAndTheDeliveryUnchanged() {
        long spyErrors = AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS);

        Map<String, Object> pub = publish(opts("path", "client", "hostile", true));
        Map<String, Object> con = consume(opts("hostile", true));

        assertEquals(Collections.emptyList(), pub.get("thrown"));
        assertEquals("nothing written", Collections.emptyMap(), wire(pub));
        TraceRecord send = onlySpan("send");
        assertEquals("orders", attr(send, "messaging.destination.name"));
        assertNull(attr(send, "messaging.message.id"));
        assertFalse(isError(send));
        assertEquals("the confirmation reached the application's handler", Collections.singletonList(Boolean.TRUE),
            pub.get("confirmed"));
        assertEquals(1, spans("settle").size());
        assertEquals(Collections.singletonMap("[rabbitmq, send, orders, null, null]", 1L), series(SENT));

        assertEquals(1, con.get("delivered"));
        assertEquals(Collections.emptyList(), con.get("thrown"));
        TraceRecord root = onlySpan("process");
        assertEquals("s1", attr(root, "messaging.destination.name"));
        assertNull(attr(root, "messaging.message.id"));
        assertEquals(Collections.singletonMap("[rabbitmq, process, s1, null]", 1L), series(CONSUMED));
        assertEquals(spyErrors, AgentDiagnostics.get(AgentDiagnostics.SPY_ERRORS));
    }
}
