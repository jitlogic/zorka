package org.apache.kafka.clients.consumer;

public class ConsumerGroupMetadata {

    private final String groupId;

    public ConsumerGroupMetadata(String groupId) {
        this.groupId = groupId;
    }

    public String groupId() {
        return groupId;
    }
}
