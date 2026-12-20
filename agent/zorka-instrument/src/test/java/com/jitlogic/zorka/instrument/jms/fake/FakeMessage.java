package com.jitlogic.zorka.instrument.jms.fake;

import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stands in for {@code javax.jms.Message} / {@code jakarta.jms.Message}: object and string properties, the
 * {@code JMS*} headers and the destination. A message that was already sent is read-only: then
 * {@code setStringProperty} throws, as a real provider's message does; {@link #rejectDashes()} makes it throw for a
 * name that is not a Java identifier, as Artemis does.
 */
public class FakeMessage {

    private final Map<String, Object> props = new LinkedHashMap<String, Object>();
    private boolean readOnly;
    private boolean rejectDashes;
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
    private Object destination;

    /** Text of a {@code TextMessage}; the other fake messages have no {@code getText()}. */
    public FakeMessage text(String text) {
        this.text = text;
        return this;
    }

    public FakeMessage id(String id) {
        this.id = id;
        return this;
    }

    public FakeMessage redelivered(boolean redelivered) {
        this.redelivered = redelivered;
        return this;
    }

    public FakeMessage destination(Object destination) {
        this.destination = destination;
        return this;
    }

    /** An object property ({@code JMSXDeliveryCount} is an {@code Integer}). */
    public FakeMessage objectProperty(String name, Object value) {
        props.put(name, value);
        return this;
    }

    public String getJMSMessageID() {
        return id;
    }

    /** As the provider does during a send. */
    public void setJMSMessageID(String id) {
        this.id = id;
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

    public Object getJMSDestination() {
        return destination;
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

    /** Property setters throw for a name with {@code -} (Artemis' {@code checkProperty}). */
    public FakeMessage rejectDashes() {
        this.rejectDashes = true;
        return this;
    }

    public FakeMessage property(String name, String value) {
        props.put(name, value);
        return this;
    }

    public Map<String, Object> properties() {
        return props;
    }

    public boolean propertyExists(String name) {
        return props.containsKey(name);
    }

    public String getStringProperty(String name) {
        Object v = props.get(name);
        return v != null ? v.toString() : null;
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
        if (rejectDashes && name.indexOf('-') >= 0) {
            throw new IllegalArgumentException("Invalid Java identifier: " + name);
        }
        props.put(name, value);
    }
}
