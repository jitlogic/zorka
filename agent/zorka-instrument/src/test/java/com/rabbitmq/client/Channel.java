package com.rabbitmq.client;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Fake of {@code com.rabbitmq.client.Channel}: publish (every arity), consume and the connection. */
public interface Channel {

    Connection getConnection();

    void basicPublish(String exchange, String routingKey, AMQP.BasicProperties props, byte[] body)
        throws IOException;

    void basicPublish(String exchange, String routingKey, boolean mandatory, AMQP.BasicProperties props,
                      byte[] body) throws IOException;

    void basicPublish(String exchange, String routingKey, boolean mandatory, boolean immediate,
                      AMQP.BasicProperties props, byte[] body) throws IOException;

    /** The 5.37 form; a default method of the interface, as in the client. */
    default void basicPublish(String exchange, String routingKey, boolean mandatory, boolean immediate,
                              AMQP.BasicProperties props, ByteBuffer body, WriteListener listener)
        throws IOException {
        throw new UnsupportedOperationException();
    }

    String basicConsume(String queue, boolean autoAck, Consumer callback) throws IOException;

    String basicConsume(String queue, boolean autoAck, DeliverCallback deliverCallback) throws IOException;
}
