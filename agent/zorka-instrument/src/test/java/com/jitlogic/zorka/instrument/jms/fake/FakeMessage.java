package com.jitlogic.zorka.instrument.jms.fake;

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
