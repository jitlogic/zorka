package com.rabbitmq.client.impl;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Consumer;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.WriteListener;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Fake of {@code com.rabbitmq.client.impl.ChannelN}: 4 → 5 → 6 argument {@code basicPublish}; with
 * {@link #modern} (amqp-client 5.37) the 6-argument {@code byte[]} form delegates to the 7-argument
 * {@code ByteBuffer} form, which publishes. {@code basicConsume} with a {@code DeliverCallback} wraps it in an
 * anonymous {@code Consumer} ({@code ChannelN$1}), as the client's {@code ChannelN$4..$8} do.
 */
public class ChannelN implements Channel {

    private final AMQConnection connection;
    public boolean modern;

    public ChannelN(AMQConnection connection) {
        this.connection = connection;
    }

    @Override
    public Connection getConnection() {
        return connection;
    }

    @Override
    public void basicPublish(String exchange, String routingKey, AMQP.BasicProperties props, byte[] body)
        throws IOException {
        basicPublish(exchange, routingKey, false, props, body);
    }

    @Override
    public void basicPublish(String exchange, String routingKey, boolean mandatory, AMQP.BasicProperties props,
                             byte[] body) throws IOException {
        basicPublish(exchange, routingKey, mandatory, false, props, body);
    }

    @Override
    public void basicPublish(String exchange, String routingKey, boolean mandatory, boolean immediate,
                             AMQP.BasicProperties props, byte[] body) throws IOException {
        if (modern) {
            basicPublish(exchange, routingKey, mandatory, immediate, props, ByteBuffer.wrap(body), null);
            return;
        }
        connection.publish(exchange, routingKey, props, body);
    }

    @Override
    public void basicPublish(String exchange, String routingKey, boolean mandatory, boolean immediate,
                             AMQP.BasicProperties props, ByteBuffer body, WriteListener listener)
        throws IOException {
        byte[] b = new byte[body.remaining()];
        body.duplicate().get(b);
        connection.publish(exchange, routingKey, props, b);
    }

    @Override
    public String basicConsume(String queue, boolean autoAck, Consumer callback) {
        connection.consume(queue, callback);
        return "ctag-1";
    }

    @Override
    public String basicConsume(String queue, boolean autoAck, final DeliverCallback deliverCallback) {
        connection.consume(queue, new Consumer() {
            @Override
            public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties,
                                       byte[] body) throws IOException {
                deliverCallback.handle(consumerTag, new Delivery(envelope, properties, body));
            }
        });
        return "ctag-1";
    }
}
