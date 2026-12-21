package org.apache.pulsar.common.api.proto;

/** Fake of a metadata property; {@code setKey} can be made to throw (a hostile carrier). */
public final class KeyValue {

    /** When set, {@code setKey} throws it. */
    public static volatile RuntimeException failSetKey;

    private String key;
    private String value;

    public String getKey() {
        return key;
    }

    public String getValue() {
        return value;
    }

    public KeyValue setKey(String key) {
        RuntimeException e = failSetKey;
        if (e != null) {
            throw e;
        }
        this.key = key;
        return this;
    }

    public KeyValue setValue(String value) {
        this.value = value;
        return this;
    }
}
