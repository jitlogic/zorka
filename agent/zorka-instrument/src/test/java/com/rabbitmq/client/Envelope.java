package com.rabbitmq.client;

/** Fake of {@code com.rabbitmq.client.Envelope}. */
public class Envelope {
    private final long deliveryTag;
    private final boolean redeliver;
    private final String exchange;
    private final String routingKey;

    public Envelope(long deliveryTag, boolean redeliver, String exchange, String routingKey) {
        this.deliveryTag = deliveryTag;
        this.redeliver = redeliver;
        this.exchange = exchange;
        this.routingKey = routingKey;
    }

    public long getDeliveryTag() {
        return deliveryTag;
    }

    public boolean isRedeliver() {
        return redeliver;
    }

    public String getExchange() {
        return exchange;
    }

    public String getRoutingKey() {
        return routingKey;
    }
}
