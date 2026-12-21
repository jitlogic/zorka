package com.rabbitmq.client.amqp;

/** Fake of {@code com.rabbitmq.client.amqp.Message}: application properties, id, address and body. */
public interface Message {

    Object property(String key);

    Message property(String key, boolean value);

    Message property(String key, int value);

    Message property(String key, long value);

    Message property(String key, byte[] value);

    Message property(String key, String value);

    boolean hasProperty(String key);

    Object messageId();

    Message messageId(String id);

    String to();

    Message to(String address);

    byte[] body();
}
