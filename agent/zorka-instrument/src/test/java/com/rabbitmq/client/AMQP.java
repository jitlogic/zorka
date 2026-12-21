package com.rabbitmq.client;

import java.util.Map;

/** Fake of {@code com.rabbitmq.client.AMQP}: its immutable {@code BasicProperties}. */
public interface AMQP {

    /**
     * Fake of {@code AMQP.BasicProperties}: immutable; its headers map is whatever the application built it with
     * (possibly shared, unmodifiable or null).
     */
    class BasicProperties implements com.rabbitmq.client.BasicProperties {
        private final Map<String, Object> headers;
        private final String messageId;
        private final String correlationId;
        private final String replyTo;

        public BasicProperties(Map<String, Object> headers, String messageId, String correlationId, String replyTo) {
            this.headers = headers;
            this.messageId = messageId;
            this.correlationId = correlationId;
            this.replyTo = replyTo;
        }

        @Override
        public Map<String, Object> getHeaders() {
            return headers;
        }

        @Override
        public String getMessageId() {
            return messageId;
        }

        @Override
        public String getCorrelationId() {
            return correlationId;
        }

        @Override
        public String getReplyTo() {
            return replyTo;
        }
    }
}
