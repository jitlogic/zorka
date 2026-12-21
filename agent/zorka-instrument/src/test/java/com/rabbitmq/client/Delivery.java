package com.rabbitmq.client;

/** Fake of {@code com.rabbitmq.client.Delivery}. */
public class Delivery {
    private final Envelope envelope;
    private final AMQP.BasicProperties properties;
    private final byte[] body;

    public Delivery(Envelope envelope, AMQP.BasicProperties properties, byte[] body) {
        this.envelope = envelope;
        this.properties = properties;
        this.body = body;
    }

    public Envelope getEnvelope() {
        return envelope;
    }

    public AMQP.BasicProperties getProperties() {
        return properties;
    }

    public byte[] getBody() {
        return body;
    }
}
