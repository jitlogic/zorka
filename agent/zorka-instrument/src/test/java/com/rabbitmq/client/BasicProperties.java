package com.rabbitmq.client;

import java.util.Map;

/** Fake of {@code com.rabbitmq.client.BasicProperties}. */
public interface BasicProperties {

    Map<String, Object> getHeaders();

    String getMessageId();

    String getCorrelationId();

    String getReplyTo();
}
