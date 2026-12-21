package org.apache.pulsar.client.impl;

import org.apache.pulsar.client.api.Message;
import org.apache.pulsar.client.api.MessageId;
import org.apache.pulsar.common.api.proto.KeyValue;
import org.apache.pulsar.common.api.proto.MessageMetadata;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Fake message: the properties live in the metadata; {@code getProperties()} caches a map of them on first call, as
 * the client does (a property added later is not seen through it).
 */
public class MessageImpl<T> implements Message<T> {

    private final MessageMetadata metadata = new MessageMetadata();
    private final T value;
    private String topic;
    private int redeliveryCount;
    private MessageId messageId;
    private Map<String, String> properties;
    /** Calls of {@code getProperties()} (the producer carrier must make none). */
    public int propertiesCalls;

    public MessageImpl(String topic, T value) {
        this.topic = topic;
        this.value = value;
    }

    public MessageMetadata getMessageBuilder() {
        return metadata;
    }

    /** The message as a consumer receives it: same properties, value, id and topic, the given redelivery count. */
    public MessageImpl<T> received(String topicName, MessageId id, int redeliveries) {
        MessageImpl<T> m = new MessageImpl<T>(topicName, value);
        for (KeyValue kv : metadata.getPropertiesList()) {
            m.metadata.addProperty().setKey(kv.getKey()).setValue(kv.getValue());
        }
        m.messageId = id;
        m.redeliveryCount = redeliveries;
        return m;
    }

    @Override
    public synchronized Map<String, String> getProperties() {
        propertiesCalls++;
        if (properties == null) {
            Map<String, String> m = new HashMap<String, String>();
            for (KeyValue kv : metadata.getPropertiesList()) {
                m.put(kv.getKey(), kv.getValue());
            }
            properties = Collections.unmodifiableMap(m);
        }
        return properties;
    }

    @Override
    public String getProperty(String name) {
        return getProperties().get(name);
    }

    @Override
    public String getTopicName() {
        return topic;
    }

    @Override
    public int getRedeliveryCount() {
        return redeliveryCount;
    }

    @Override
    public MessageId getMessageId() {
        return messageId;
    }

    @Override
    public T getValue() {
        return value;
    }
}
