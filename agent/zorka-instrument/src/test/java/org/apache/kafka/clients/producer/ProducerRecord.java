package org.apache.kafka.clients.producer;

import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.header.internals.RecordHeaders;

public class ProducerRecord<K, V> {

    private final String topic;
    private final Integer partition;
    private final Headers headers;
    private final K key;
    private final V value;

    public ProducerRecord(String topic, Integer partition, K key, V value) {
        this.topic = topic;
        this.partition = partition;
        this.headers = new RecordHeaders();
        this.key = key;
        this.value = value;
    }

    public String topic() {
        return topic;
    }

    public Integer partition() {
        return partition;
    }

    public Headers headers() {
        return headers;
    }

    public K key() {
        return key;
    }

    public V value() {
        return value;
    }
}
