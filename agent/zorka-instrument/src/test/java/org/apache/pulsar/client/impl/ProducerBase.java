package org.apache.pulsar.client.impl;

/** Fake producer base: the topic (a partition's own name for a partition producer). */
public abstract class ProducerBase<T> {

    protected final String topic;

    protected ProducerBase(String topic) {
        this.topic = topic;
    }

    public String getTopic() {
        return topic;
    }
}
