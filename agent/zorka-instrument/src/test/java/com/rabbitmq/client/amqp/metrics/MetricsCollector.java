package com.rabbitmq.client.amqp.metrics;

/** Fake of {@code com.rabbitmq.client.amqp.metrics.MetricsCollector}: only the disposition of a settle. */
public interface MetricsCollector {

    /** How a delivery was settled. */
    enum ConsumeDisposition {
        ACCEPTED, DISCARDED, REQUEUED
    }
}
