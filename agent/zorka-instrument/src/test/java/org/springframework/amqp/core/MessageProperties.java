package org.springframework.amqp.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Fake of {@code org.springframework.amqp.core.MessageProperties} with the members of spring-amqp 3.0.10/4.2.1 the
 * {@code messaging/rabbit} Module reads; the headers map is mutable and per message, as in Spring.
 */
public class MessageProperties {

    private final Map<String, Object> headers;
    private String messageId;
    private String correlationId;
    private String replyTo;
    private String contentType;
    private Integer priority;
    private MessageDeliveryMode deliveryMode = MessageDeliveryMode.PERSISTENT;
    private String receivedExchange;
    private String receivedRoutingKey;
    private String consumerQueue;
    private long deliveryTag;

    public MessageProperties() {
        this(new HashMap<String, Object>());
    }

    MessageProperties(Map<String, Object> headers) {
        this.headers = headers;
    }

    public Map<String, Object> getHeaders() {
        return headers;
    }

    public void setHeader(String key, Object value) {
        headers.put(key, value);
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String getReplyTo() {
        return replyTo;
    }

    public void setReplyTo(String replyTo) {
        this.replyTo = replyTo;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public Integer getPriority() {
        return priority;
    }

    public void setPriority(Integer priority) {
        this.priority = priority;
    }

    public MessageDeliveryMode getDeliveryMode() {
        return deliveryMode;
    }

    public void setDeliveryMode(MessageDeliveryMode deliveryMode) {
        this.deliveryMode = deliveryMode;
    }

    public String getReceivedExchange() {
        return receivedExchange;
    }

    public void setReceivedExchange(String receivedExchange) {
        this.receivedExchange = receivedExchange;
    }

    public String getReceivedRoutingKey() {
        return receivedRoutingKey;
    }

    public void setReceivedRoutingKey(String receivedRoutingKey) {
        this.receivedRoutingKey = receivedRoutingKey;
    }

    public String getConsumerQueue() {
        return consumerQueue;
    }

    public void setConsumerQueue(String consumerQueue) {
        this.consumerQueue = consumerQueue;
    }

    public long getDeliveryTag() {
        return deliveryTag;
    }

    public void setDeliveryTag(long deliveryTag) {
        this.deliveryTag = deliveryTag;
    }
}
