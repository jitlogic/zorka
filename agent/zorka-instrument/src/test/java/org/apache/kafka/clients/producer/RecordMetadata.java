package org.apache.kafka.clients.producer;

import org.apache.kafka.common.TopicPartition;

public final class RecordMetadata {

    private final long offset;
    private final TopicPartition topicPartition;

    public RecordMetadata(TopicPartition topicPartition, long offset) {
        this.offset = offset;
        this.topicPartition = topicPartition;
    }

    public long offset() {
        return offset;
    }

    public int partition() {
        return topicPartition.partition();
    }

    public String topic() {
        return topicPartition.topic();
    }
}
