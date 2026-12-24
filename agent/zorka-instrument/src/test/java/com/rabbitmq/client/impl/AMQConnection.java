package com.rabbitmq.client.impl;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Consumer;
import com.rabbitmq.client.Envelope;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fake of {@code com.rabbitmq.client.impl.AMQConnection}, and the broker: a publish to the default exchange is
 * delivered at once, on the publishing thread, to the consumer of the queue named by the routing key (if any);
 * every publish is recorded as the broker got it. With {@link #publishFails} set, a publish throws an
 * {@code IOException} before it is recorded, as a broken connection does.
 */
public class AMQConnection implements Connection {

    /** A message as the broker got it. */
    public static final class Wire {
        public final String exchange;
        public final String routingKey;
        public final AMQP.BasicProperties props;
        public final byte[] body;

        Wire(String exchange, String routingKey, AMQP.BasicProperties props, byte[] body) {
            this.exchange = exchange;
            this.routingKey = routingKey;
            this.props = props;
            this.body = body;
        }

        /** The headers as the broker got them (a copy, strings as strings). */
        public Map<String, Object> headers() {
            Map<String, Object> h = new LinkedHashMap<String, Object>();
            if (props != null && props.getHeaders() != null) {
                for (Map.Entry<String, Object> e : props.getHeaders().entrySet()) {
                    h.put(e.getKey(), e.getValue() != null ? e.getValue().toString() : null);
                }
            }
            return h;
        }
    }

    public final List<Wire> published = new ArrayList<Wire>();
    /** Makes every publish fail with an {@code IOException}, as {@code basicPublish} of a broken connection does. */
    public boolean publishFails;
    private final Map<String, Consumer> consumers = new HashMap<String, Consumer>();
    private final InetAddress address;
    private final int port;
    private long deliveryTag;
    private boolean defer;
    private final List<Runnable> deferred = new ArrayList<Runnable>();

    public AMQConnection(InetAddress address, int port) {
        this.address = address;
        this.port = port;
    }

    @Override
    public InetAddress getAddress() {
        return address;
    }

    @Override
    public int getPort() {
        return port;
    }

    @Override
    public String getId() {
        return "conn-1";
    }

    void consume(String queue, Consumer consumer) {
        consumers.put(queue, consumer);
    }

    /**
     * While deferring, deliveries wait (as on the broker, they arrive after the publish returned); ending it
     * delivers them, in order, on this thread.
     */
    public void deferDeliveries(boolean on) throws IOException {
        defer = on;
        if (!on) {
            List<Runnable> d = new ArrayList<Runnable>(deferred);
            deferred.clear();
            for (Runnable r : d) {
                r.run();
            }
        }
    }

    void publish(final String exchange, final String routingKey, final AMQP.BasicProperties props,
                 final byte[] body) throws IOException {
        if (publishFails) {
            throw new IOException("publish failed");
        }
        published.add(new Wire(exchange, routingKey, props, body));
        final Consumer c = "".equals(exchange) ? consumers.get(routingKey) : null;
        if (c == null) {
            return;
        }
        final Envelope env = new Envelope(++deliveryTag, false, exchange, routingKey);
        Runnable delivery = () -> {
            try {
                c.handleDelivery("ctag-1", env, props, body);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        };
        if (defer) {
            deferred.add(delivery);
        } else {
            delivery.run();
        }
    }
}
