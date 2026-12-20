package com.jitlogic.zorka.instrument.jms.fake;

import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stands in for {@code javax.jms.Message}: string properties; a message that was already sent is read-only, and
 * then {@code setStringProperty} throws, as a real provider's message does.
 */
public class FakeMessage {

    private final Map<String, String> props = new LinkedHashMap<String, String>();
    private boolean readOnly;
    private int writes;

    private String id = "ID:42";
    private String correlationId = "corr-1";
    private long timestamp = 1700000000000L;
    private int deliveryMode = 2;
    private boolean redelivered;
    private String type = "order";
    private int priority = 7;
    private long expiration;
    private String text;

    /** Text of a {@code TextMessage}; the other fake messages have no {@code getText()}. */
    public FakeMessage text(String text) {
        this.text = text;
        return this;
    }

    public String getJMSMessageID() {
        return id;
    }

    public String getJMSCorrelationID() {
        return correlationId;
    }

    public long getJMSTimestamp() {
        return timestamp;
    }

    public int getJMSDeliveryMode() {
        return deliveryMode;
    }

    public boolean getJMSRedelivered() {
        return redelivered;
    }

    public String getJMSType() {
        return type;
    }

    public int getJMSPriority() {
        return priority;
    }

    public long getJMSExpiration() {
        return expiration;
    }

    public String getText() {
        return text;
    }

    public Enumeration<String> getPropertyNames() {
        return Collections.enumeration(props.keySet());
    }

    public Object getObjectProperty(String name) {
        return props.get(name);
    }

    public FakeMessage readOnly() {
        this.readOnly = true;
        return this;
    }

    public FakeMessage property(String name, String value) {
        props.put(name, value);
        return this;
    }

    public Map<String, String> properties() {
        return props;
    }

    public boolean propertyExists(String name) {
        return props.containsKey(name);
    }

    public String getStringProperty(String name) {
        return props.get(name);
    }

    /** Calls of {@code setStringProperty}, failed ones included. */
    public int writes() {
        return writes;
    }

    public void setStringProperty(String name, String value) {
        writes++;
        if (readOnly) {
            throw new IllegalStateException("Message is read-only (already sent)");
        }
        props.put(name, value);
    }
}
