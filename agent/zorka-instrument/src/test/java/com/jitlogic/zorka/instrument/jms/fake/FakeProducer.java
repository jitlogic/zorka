package com.jitlogic.zorka.instrument.jms.fake;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stands in for a JMS 2.0 {@code JMSProducer}: its own string properties, which the client copies onto the message
 * inside {@code send(Destination, Message)} ({@link #copyTo}).
 */
public class FakeProducer {

    private final Map<String, String> props = new LinkedHashMap<String, String>();

    public FakeProducer setProperty(String name, String value) {
        props.put(name, value);
        return this;
    }

    public boolean propertyExists(String name) {
        return props.containsKey(name);
    }

    public String getStringProperty(String name) {
        return props.get(name);
    }

    /** What the client does before handing the message to its {@code MessageProducer}. */
    public void copyTo(FakeMessage msg) {
        for (Map.Entry<String, String> e : props.entrySet()) {
            msg.property(e.getKey(), e.getValue());
        }
    }
}
