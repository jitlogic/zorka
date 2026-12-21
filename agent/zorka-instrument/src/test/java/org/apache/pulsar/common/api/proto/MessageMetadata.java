package org.apache.pulsar.common.api.proto;

import java.util.ArrayList;
import java.util.List;

/** Fake of the message metadata: the properties as a list of key/value entries. */
public final class MessageMetadata {

    /** When set, {@code addProperty} throws it. */
    public static volatile RuntimeException failAddProperty;

    private final List<KeyValue> properties = new ArrayList<KeyValue>();

    public int getPropertiesCount() {
        return properties.size();
    }

    public KeyValue getPropertyAt(int index) {
        return properties.get(index);
    }

    public List<KeyValue> getPropertiesList() {
        return properties;
    }

    public KeyValue addProperty() {
        RuntimeException e = failAddProperty;
        if (e != null) {
            throw e;
        }
        KeyValue kv = new KeyValue();
        properties.add(kv);
        return kv;
    }
}
