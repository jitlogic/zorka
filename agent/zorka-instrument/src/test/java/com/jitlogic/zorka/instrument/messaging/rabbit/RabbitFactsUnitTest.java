package com.jitlogic.zorka.instrument.messaging.rabbit;

import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Envelope;
import org.junit.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

/**
 * The record fields {@link RabbitFacts} and {@link RabbitCarrier} read from application objects: getters that throw,
 * getters that return null, proxied and non-public receivers, and no warning for healthy objects.
 */
public class RabbitFactsUnitTest {

    private final List<String> warnings = new ArrayList<String>();
    private final DynImpl dyn = new DynImpl(warnings::add);

    /** Properties whose {@code getMessageId} and {@code getReceivedExchange} throw. */
    public static class HostileProperties extends MessageProperties {
        @Override
        public String getMessageId() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String getReceivedExchange() {
            throw new IllegalStateException("hostile");
        }
    }

    /** A message whose body cannot be read. */
    public static class HostileBody extends Message {
        public HostileBody(MessageProperties p) {
            super(new byte[0], p);
        }

        @Override
        public Object getBody() {
            throw new IllegalStateException("hostile");
        }
    }

    /** Properties with every getter null (the primitive delivery tag 0). */
    public static class NullProperties extends MessageProperties {
        @Override
        public Map<String, Object> getHeaders() {
            return null;
        }

        @Override
        public MessageDeliveryMode getDeliveryMode() {
            return null;
        }
    }

    public static class NullMessage extends Message {
        public NullMessage() {
            super(null, new NullProperties());
        }
    }

    public static class HostileEnvelope extends Envelope {
        public HostileEnvelope() {
            super(9L, false, "ex", "rk");
        }

        @Override
        public String getExchange() {
            throw new IllegalStateException("hostile");
        }
    }

    public static class HostileBasicProperties implements com.rabbitmq.client.BasicProperties {
        @Override
        public Map<String, Object> getHeaders() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String getMessageId() {
            throw new IllegalStateException("hostile");
        }

        @Override
        public String getCorrelationId() {
            return "c-1";
        }

        @Override
        public String getReplyTo() {
            return null;
        }
    }

    /** As the connections of amqp-client wrappers: a class only its own package sees. */
    private static final class HiddenConnection implements Connection {
        private final InetAddress address;
        private final int port;
        private final boolean hostileAddress;

        HiddenConnection(InetAddress address, int port, boolean hostileAddress) {
            this.address = address;
            this.port = port;
            this.hostileAddress = hostileAddress;
        }

        @Override
        public InetAddress getAddress() {
            if (hostileAddress) {
                throw new IllegalStateException("hostile");
            }
            return address;
        }

        @Override
        public int getPort() {
            return port;
        }

        @Override
        public String getId() {
            return "client-1";
        }
    }

    /** As Spring's cached channels: a JDK proxy. */
    private static Channel channel(final Connection conn) {
        return (Channel) Proxy.newProxyInstance(RabbitFactsUnitTest.class.getClassLoader(),
            new Class<?>[]{Channel.class}, new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) {
                    return "getConnection".equals(method.getName()) ? conn : null;
                }
            });
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> rec = new HashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            rec.put((String) kv[i], kv[i + 1]);
        }
        return rec;
    }

    private static Map<String, Object> run(SpyProcessor p, Object... kv) {
        return p.process(rec(kv));
    }

    private static <T extends MessageProperties> T received(T p) {
        p.setCorrelationId("c-1");
        p.setContentType("text/plain");
        p.setPriority(3);
        p.setReceivedExchange("ex");
        p.setReceivedRoutingKey("rk");
        p.setConsumerQueue("q");
        p.setDeliveryTag(7L);
        return p;
    }

    @Test
    public void aThrowingGetterLeavesItsFieldUnsetAndTheFieldsAfterItSet() {
        Message m = new HostileBody(received(new HostileProperties()));

        Map<String, Object> r = run(RabbitFacts.springMessage(dyn, true), RabbitFacts.MSG, m);

        Map<String, Object> expected = rec(RabbitFacts.MSG, m, RabbitFacts.HEADERS,
            m.getMessageProperties().getHeaders(), RabbitFacts.CORR_ID, "c-1", RabbitFacts.CONTENT_TYPE, "text/plain",
            RabbitFacts.PRIORITY, 3, RabbitFacts.DELIVERY_MODE, "PERSISTENT", RabbitFacts.RKEY, "rk",
            RabbitFacts.QUEUE, "q", RabbitFacts.DELIVERY_TAG, 7L);
        assertEquals(expected, r);
    }

    @Test
    public void aReceivedMessageWithNullGettersRemovesTheFields() {
        Message m = new NullMessage();
        String[] fields = {RabbitFacts.HEADERS, RabbitFacts.MSG_ID, RabbitFacts.CORR_ID, RabbitFacts.BODY_SIZE,
            RabbitFacts.CONTENT_TYPE, RabbitFacts.PRIORITY, RabbitFacts.DELIVERY_MODE, RabbitFacts.EXCH,
            RabbitFacts.RKEY, RabbitFacts.QUEUE, RabbitFacts.DELIVERY_TAG};
        Map<String, Object> rec = rec(RabbitFacts.MSG, m);
        for (String f : fields) {
            rec.put(f, "stale");
        }

        RabbitFacts.springMessage(dyn, true).process(rec);

        assertEquals(rec(RabbitFacts.MSG, m), rec);
        assertEquals(Collections.emptyList(), warnings);
    }

    @Test
    public void theServerOfAProxiedChannelAndANonPublicConnection() throws Exception {
        InetAddress addr = InetAddress.getByAddress(new byte[]{10, 0, 0, 1});
        Channel ch = channel(new HiddenConnection(addr, 5672, false));

        Map<String, Object> r = run(RabbitFacts.server(dyn), RabbitFacts.CHANNEL, ch);

        assertEquals("10.0.0.1", r.get(RabbitFacts.SERVER_ADDR));
        assertEquals(5672, r.get(RabbitFacts.SERVER_PORT));
        assertEquals("client-1", r.get(RabbitFacts.CLIENT_ID));
        assertEquals(Collections.emptyList(), warnings);
    }

    @Test
    public void aServerWithoutAddressAndPort() {
        Channel ch = channel(new HiddenConnection(null, 0, false));

        Map<String, Object> r = run(RabbitFacts.server(dyn), RabbitFacts.CHANNEL, ch);

        assertSame(ch, r.remove(RabbitFacts.CHANNEL));
        assertEquals(rec(RabbitFacts.CLIENT_ID, "client-1"), r);
    }

    @Test
    public void aThrowingAddressLeavesThePortAndTheClientId() {
        Channel ch = channel(new HiddenConnection(null, 5672, true));

        Map<String, Object> r = run(RabbitFacts.server(dyn), RabbitFacts.CHANNEL, ch);

        assertSame(ch, r.remove(RabbitFacts.CHANNEL));
        assertEquals(rec(RabbitFacts.SERVER_PORT, 5672, RabbitFacts.CLIENT_ID, "client-1"), r);
    }

    @Test
    public void anEnvelopeWithAThrowingGetterKeepsTheOtherFacts() {
        Envelope env = new HostileEnvelope();

        Map<String, Object> r = run(RabbitFacts.envelope(dyn), RabbitFacts.ENV, env);

        assertEquals(rec(RabbitFacts.ENV, env, RabbitFacts.RKEY, "rk", RabbitFacts.DELIVERY_TAG, 9L), r);
    }

    @Test
    public void basicPropertiesWithThrowingGettersKeepTheOtherFacts() {
        Object p = new HostileBasicProperties();

        Map<String, Object> r = run(RabbitFacts.clientMessage(dyn), RabbitFacts.PROPS, p);

        assertEquals(rec(RabbitFacts.PROPS, p, RabbitFacts.CORR_ID, "c-1"), r);
        assertEquals(null, new RabbitCarrier(dyn).get(p, "traceparent"));
        Map<String, Object> copied = run(RabbitCarrier.headersInto(new RabbitCarrier(dyn), RabbitFacts.PROPS),
            RabbitFacts.PROPS, p);
        assertEquals(rec(RabbitFacts.PROPS, p), copied);
    }

    @Test
    public void healthyObjectsRaiseNoWarning() throws Exception {
        MessageProperties p = received(new MessageProperties());
        p.setMessageId("m-1");
        Message m = new Message("hi".getBytes("UTF-8"), p);
        AMQP.BasicProperties bp = new AMQP.BasicProperties(new HashMap<String, Object>(), "m-2", "c-2", null);
        RabbitCarrier carrier = new RabbitCarrier(dyn);

        run(RabbitFacts.springMessage(dyn, true), RabbitFacts.MSG, m);
        run(RabbitFacts.springMessage(dyn, false), RabbitFacts.MSG, m);
        Map<String, Object> headers = run(RabbitFacts.springHeaders(dyn), RabbitFacts.MSG, m);
        run(RabbitFacts.clientMessage(dyn), RabbitFacts.PROPS, bp);
        run(RabbitFacts.envelope(dyn), RabbitFacts.ENV, new Envelope(1L, false, "e", "k"));
        run(RabbitFacts.server(dyn), RabbitFacts.CHANNEL,
            channel(new HiddenConnection(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}), 5672, false)));
        carrier.get(m, "traceparent");
        carrier.get(bp, "traceparent");
        carrier.set(m, "traceparent", "x");

        assertSame(p.getHeaders(), headers.get(RabbitFacts.HEADERS));
        assertEquals("x", carrier.get(p, "traceparent"));
        assertEquals(Collections.emptyList(), warnings);
    }
}
