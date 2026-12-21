package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.core.dyn.DynImpl;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.impl.LongStringHelper;
import org.junit.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/**
 * {@link RabbitCarrier} (trace headers of Spring messages, their properties, header maps and amqp-client
 * {@code BasicProperties}) and the record processors of {@link RabbitFacts}, including the faults of acceptance
 * item 6: nulls, throwing getters, read-only maps and unexpected types.
 */
public class RabbitCarrierUnitTest {

    private static final String TP = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    private final List<String> warnings = new ArrayList<String>();
    private final DynImpl dyn = new DynImpl(warnings::add);
    private final RabbitCarrier carrier = new RabbitCarrier(dyn);

    /** A Spring message whose every getter throws. */
    public static class HostileMessage extends Message {
        public HostileMessage() {
            super(new byte[0], new MessageProperties());
        }

        @Override
        public MessageProperties getMessageProperties() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public Object getBody() {
            throw new IllegalStateException("hostile");
        }
    }

    private static Message spring(Map<String, Object> headers) {
        MessageProperties p = new MessageProperties();
        p.getHeaders().putAll(headers);
        return new Message("hello".getBytes(StandardCharsets.UTF_8), p);
    }

    private static Map<String, Object> tp() {
        return Collections.<String, Object>singletonMap("traceparent", TP);
    }

    @Test
    public void readsHeadersOfEveryCarrierType() {
        Message m = spring(tp());
        assertEquals(TP, carrier.get(m, "traceparent"));
        assertEquals(TP, carrier.get(m.getMessageProperties(), "traceparent"));
        assertEquals(TP, carrier.get(new HashMap<String, Object>(tp()), "traceparent"));
        assertEquals(TP, carrier.get(new AMQP.BasicProperties(tp(), null, null, null), "traceparent"));
        assertNull(carrier.get(m, "b3"));
    }

    @Test
    public void longStringsAndBytesAreReadAsUtf8Strings() {
        Map<String, Object> h = new HashMap<String, Object>();
        h.put("traceparent", LongStringHelper.asLongString(TP));
        h.put("b3", "x-y-1".getBytes(StandardCharsets.UTF_8));
        AMQP.BasicProperties p = new AMQP.BasicProperties(h, null, null, null);
        assertEquals(TP, carrier.get(p, "traceparent"));
        assertEquals("x-y-1", carrier.get(p, "b3"));
    }

    @Test
    public void writesIntoTheSpringMessageHeaders() {
        Message m = spring(Collections.<String, Object>emptyMap());
        carrier.set(m, "traceparent", TP);
        assertEquals(TP, m.getMessageProperties().getHeaders().get("traceparent"));
        carrier.set(m.getMessageProperties(), "tracestate", "a=b");
        assertEquals("a=b", m.getMessageProperties().getHeaders().get("tracestate"));
    }

    @Test
    public void neverWritesBasicPropertiesOrAPlainMap() {
        Map<String, Object> shared = new HashMap<String, Object>();
        AMQP.BasicProperties p = new AMQP.BasicProperties(shared, null, null, null);
        for (Object c : new Object[]{p, shared, "a string", null, 42}) {
            try {
                carrier.set(c, "traceparent", TP);
                fail("set must throw for " + c);
            } catch (UnsupportedOperationException e) {
                // the tracer skips the carrier
            }
        }
        assertEquals(0, shared.size());
    }

    @Test
    public void aReadOnlyHeadersMapThrowsOnWriteSoTheTracerSkipsIt() {
        try {
            carrier.set(new Message(new byte[0], new MessageProperties()) {
                @Override
                public MessageProperties getMessageProperties() {
                    return new MessageProperties() {
                        @Override
                        public Map<String, Object> getHeaders() {
                            return Collections.unmodifiableMap(new HashMap<String, Object>());
                        }
                    };
                }
            }, "traceparent", TP);
            fail("expected an exception");
        } catch (UnsupportedOperationException e) {
            // expected
        }
    }

    @Test
    public void faultyCarriersGiveNoValueAndNeverThrowOnRead() {
        assertNull(carrier.get(null, "traceparent"));
        assertNull(carrier.get("a string", "traceparent"));
        assertNull(carrier.get(new HostileMessage(), "traceparent"));
        assertNull(carrier.get(new AMQP.BasicProperties(null, null, null, null), "traceparent"));
        Map<String, Object> h = new HashMap<String, Object>();
        h.put("traceparent", new Object() {
            @Override
            public String toString() {
                throw new IllegalStateException("hostile");
            }
        });
        assertNull(carrier.get(h, "traceparent"));
        try {
            carrier.set(new HostileMessage(), "traceparent", TP);
            fail("expected an exception");
        } catch (RuntimeException e) {
            // the tracer skips the carrier
        }
    }

    @Test
    public void headersIntoCopiesOnlyContextHeadersAsStrings() {
        Map<String, Object> h = new HashMap<String, Object>();
        h.put("traceparent", LongStringHelper.asLongString(TP));
        h.put("uberctx-user", "u1".getBytes(StandardCharsets.UTF_8));
        h.put("other", "x");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.MSG, new AMQP.BasicProperties(h, null, null, null));
        RabbitCarrier.headersInto(carrier, RabbitFacts.MSG).process(rec);
        assertEquals(TP, rec.get("traceparent"));
        assertEquals("u1", rec.get("uberctx-user"));
        assertFalse(rec.containsKey("other"));

        for (Object bad : new Object[]{null, "a string", new HostileMessage(), 42}) {
            Map<String, Object> r = new HashMap<String, Object>();
            r.put(RabbitFacts.MSG, bad);
            assertSame(r, RabbitCarrier.headersInto(carrier, RabbitFacts.MSG).process(r));
            assertEquals(1, r.size());
        }
    }

    @Test
    public void springMessageFactsOfASentAndAReceivedMessage() {
        Message m = spring(tp());
        MessageProperties p = m.getMessageProperties();
        p.setMessageId("m-1");
        p.setCorrelationId("c-1");
        p.setReceivedExchange("ex");
        p.setReceivedRoutingKey("rk");
        p.setConsumerQueue("q");
        p.setDeliveryTag(7L);
        p.setContentType("text/plain");
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.MSG, m);
        RabbitFacts.springMessage(dyn, true).process(rec);
        assertEquals("m-1", rec.get(RabbitFacts.MSG_ID));
        assertEquals("c-1", rec.get(RabbitFacts.CORR_ID));
        assertEquals(5, rec.get(RabbitFacts.BODY_SIZE));
        assertEquals("ex", rec.get(RabbitFacts.EXCH));
        assertEquals("rk", rec.get(RabbitFacts.RKEY));
        assertEquals("q", rec.get(RabbitFacts.QUEUE));
        assertEquals(7L, rec.get(RabbitFacts.DELIVERY_TAG));
        assertEquals("text/plain", rec.get(RabbitFacts.CONTENT_TYPE));
        assertEquals("PERSISTENT", rec.get(RabbitFacts.DELIVERY_MODE));
        assertSame(p.getHeaders(), rec.get(RabbitFacts.HEADERS));

        Map<String, Object> sent = new HashMap<String, Object>();
        sent.put(RabbitFacts.MSG, m);
        sent.put(RabbitFacts.EXCH, "orig");
        RabbitFacts.springMessage(dyn, false).process(sent);
        assertEquals("a sent message keeps the publish arguments", "orig", sent.get(RabbitFacts.EXCH));
        assertNull(sent.get(RabbitFacts.DELIVERY_TAG));
    }

    @Test
    public void clientFactsOfBasicPropertiesAndBodies() {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.PROPS, new AMQP.BasicProperties(tp(), "m-2", "c-2", null));
        rec.put(RabbitFacts.BODY, new byte[3]);
        RabbitFacts.clientMessage(dyn).process(rec);
        assertEquals("m-2", rec.get(RabbitFacts.MSG_ID));
        assertEquals("c-2", rec.get(RabbitFacts.CORR_ID));
        assertEquals(3, rec.get(RabbitFacts.BODY_SIZE));

        ByteBuffer bb = ByteBuffer.allocate(10);
        bb.position(4);
        rec.put(RabbitFacts.BODY, bb);
        RabbitFacts.clientMessage(dyn).process(rec);
        assertEquals(6, rec.get(RabbitFacts.BODY_SIZE));
        assertEquals("the application's buffer is not moved", 4, bb.position());

        Map<String, Object> env = new HashMap<String, Object>();
        env.put(RabbitFacts.ENV, new Envelope(9L, false, "", "q"));
        RabbitFacts.envelope(dyn).process(env);
        assertEquals("", env.get(RabbitFacts.EXCH));
        assertEquals("q", env.get(RabbitFacts.RKEY));
        assertEquals(9L, env.get(RabbitFacts.DELIVERY_TAG));
    }

    @Test
    public void listenerDataIsOneMessageOrABatch() {
        Message a = spring(tp());
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(RabbitFacts.DATA, a);
        RabbitFacts.listenerData().process(rec);
        assertSame(a, rec.get(RabbitFacts.MSG));
        assertNull(rec.get(RabbitFacts.BATCH));

        List<Message> list = Arrays.asList(a, spring(tp()), spring(tp()));
        rec.clear();
        rec.put(RabbitFacts.DATA, list);
        RabbitFacts.listenerData().process(rec);
        assertSame(a, rec.get(RabbitFacts.MSG));
        assertSame(list, rec.get(RabbitFacts.BATCH));
        assertEquals(3, rec.get(RabbitFacts.BATCH_SIZE));

        rec.clear();
        rec.put(RabbitFacts.DATA, new ArrayList<Object>());
        RabbitFacts.listenerData().process(rec);
        assertNull(rec.get(RabbitFacts.MSG));
        assertEquals(0, rec.get(RabbitFacts.BATCH_SIZE));
    }

    @Test
    public void theConsumerFilterDropsLibraryInternalConsumersByClassName() {
        assertNull(RabbitFacts.consumerFilter().process(rec(RabbitFacts.THIS,
            new org.springframework.amqp.rabbit.listener.BlockingQueueConsumer.InternalConsumer())));
        Map<String, Object> app = rec(RabbitFacts.THIS, new Object());
        assertSame(app, RabbitFacts.consumerFilter().process(app));
        Map<String, Object> none = rec(RabbitFacts.THIS, null);
        assertSame(none, RabbitFacts.consumerFilter().process(none));
    }

    @Test
    public void processorsNeverThrowOnUnexpectedValues() {
        Object[] bad = {null, "a string", 42, new HostileMessage(), new byte[1],
            Collections.unmodifiableMap(new HashMap<String, Object>()), new Object()};
        String[] fields = {RabbitFacts.MSG, RabbitFacts.PROPS, RabbitFacts.BODY, RabbitFacts.ENV, RabbitFacts.DATA,
            RabbitFacts.THIS, RabbitFacts.CHANNEL, RabbitFacts.EXCH, RabbitFacts.RKEY};
        for (Object v : bad) {
            Map<String, Object> rec = new HashMap<String, Object>();
            for (String f : fields) {
                rec.put(f, v);
            }
            RabbitFacts.springMessage(dyn, true).process(rec);
            RabbitFacts.springMessage(dyn, false).process(rec);
            RabbitFacts.clientMessage(dyn).process(rec);
            RabbitFacts.envelope(dyn).process(rec);
            RabbitFacts.listenerData().process(rec);
            RabbitFacts.server(dyn).process(rec);
            RabbitFacts.consumerChannel(dyn).process(rec);
            RabbitFacts.templateDefaults(dyn).process(rec);
            RabbitFacts.consumerFilter().process(rec);
            RabbitDestinations.into(RabbitDestinations.Kind.LISTENER).process(rec);
        }
    }

    private static Map<String, Object> rec(String k, Object v) {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put(k, v);
        return rec;
    }
}
