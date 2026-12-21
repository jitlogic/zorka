package org.springframework.amqp.core;

import java.util.Map;

/** Fake of {@code org.springframework.amqp.core.Message}: body, headers and the acknowledgment. */
public class Message {

    private final Object body;
    private final Map<String, Object> headers;
    private AmqpAcknowledgment acknowledgment;

    public Message(Object body, Map<String, Object> headers) {
        this.body = body;
        this.headers = headers;
    }

    public Object getBody() {
        return body;
    }

    public Map<String, Object> getHeaders() {
        return headers;
    }

    /** Stands for {@code getMessageProperties().getAmqpAcknowledgment()}. */
    public AmqpAcknowledgment getAmqpAcknowledgment() {
        return acknowledgment;
    }

    public void setAmqpAcknowledgment(AmqpAcknowledgment acknowledgment) {
        this.acknowledgment = acknowledgment;
    }
}
