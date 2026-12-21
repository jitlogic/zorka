package org.apache.kafka.common;

public final class TopicPartition {

    private final int partition;
    private final String topic;

    public TopicPartition(String topic, int partition) {
        this.partition = partition;
        this.topic = topic;
    }

    public int partition() {
        return partition;
    }

    public String topic() {
        return topic;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof TopicPartition && ((TopicPartition) o).partition == partition
            && ((TopicPartition) o).topic.equals(topic);
    }

    @Override
    public int hashCode() {
        return topic.hashCode() * 31 + partition;
    }
}
