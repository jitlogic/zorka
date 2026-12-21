package com.rabbitmq.client.amqp.impl;

import com.rabbitmq.client.amqp.Message;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fake of the package-private {@code AmqpMessage}: application properties in a map. A hostile message throws from
 * {@code property}, {@code to} and {@code messageId}.
 */
final class AmqpMessage implements Message {

    final Map<String, Object> applicationProperties = new LinkedHashMap<String, Object>();
    private final byte[] body;
    private final boolean hostile;
    private Object messageId;
    private String to;

    AmqpMessage(byte[] body, boolean hostile) {
        this.body = body;
        this.hostile = hostile;
    }

    private void check() {
        if (hostile) {
            throw new IllegalStateException("hostile message");
        }
    }

    private Message put(String key, Object value) {
        check();
        applicationProperties.put(key, value);
        return this;
    }

    @Override
    public Object property(String key) {
        check();
        return applicationProperties.get(key);
    }

    @Override
    public Message property(String key, boolean value) {
        return put(key, value);
    }

    @Override
    public Message property(String key, int value) {
        return put(key, value);
    }

    @Override
    public Message property(String key, long value) {
        return put(key, value);
    }

    @Override
    public Message property(String key, byte[] value) {
        return put(key, value);
    }

    @Override
    public Message property(String key, String value) {
        return put(key, value);
    }

    @Override
    public boolean hasProperty(String key) {
        check();
        return applicationProperties.containsKey(key);
    }

    @Override
    public Object messageId() {
        check();
        return messageId;
    }

    @Override
    public Message messageId(String id) {
        this.messageId = id;
        return this;
    }

    @Override
    public String to() {
        check();
        return to;
    }

    @Override
    public Message to(String address) {
        this.to = address;
        return this;
    }

    @Override
    public byte[] body() {
        return body;
    }

    boolean hostile() {
        return hostile;
    }

    /** The message as the receiver decodes it: the properties written before it was encoded. */
    AmqpMessage decoded() {
        AmqpMessage m = new AmqpMessage(body, false);
        m.applicationProperties.putAll(applicationProperties);
        m.messageId = messageId;
        m.to = to;
        return m;
    }
}
