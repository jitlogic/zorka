package org.springframework.amqp.core;

import java.util.Map;

/**
 * Fake of {@code org.springframework.amqp.core.Message}: body and {@link MessageProperties} (spring-rabbit), plus the
 * acknowledgment of the Spring AMQP client.
 */
public class Message {

    private final Object body;
    private final MessageProperties messageProperties;
    private AmqpAcknowledgment acknowledgment;

    /** A message whose properties hold the given headers map itself (the Spring AMQP client fakes). */
    public Message(Object body, Map<String, Object> headers) {
        this.body = body;
        this.messageProperties = new MessageProperties(headers);
    }

    public Message(byte[] body, MessageProperties messageProperties) {
        this.body = body;
        this.messageProperties = messageProperties;
    }

    public Object getBody() {
        return body;
    }

    public MessageProperties getMessageProperties() {
        return messageProperties;
    }

    /** Stands for {@code getMessageProperties().getHeaders()}. */
    public Map<String, Object> getHeaders() {
        return messageProperties != null ? messageProperties.getHeaders() : null;
    }

    /** Stands for {@code getMessageProperties().getAmqpAcknowledgment()}. */
    public AmqpAcknowledgment getAmqpAcknowledgment() {
        return acknowledgment;
    }

    public void setAmqpAcknowledgment(AmqpAcknowledgment acknowledgment) {
        this.acknowledgment = acknowledgment;
    }
}
