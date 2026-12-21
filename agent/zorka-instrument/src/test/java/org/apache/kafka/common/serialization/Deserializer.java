package org.apache.kafka.common.serialization;

/** A record key or value deserializer. */
public interface Deserializer<T> {

    T deserialize(String topic, byte[] data);
}
