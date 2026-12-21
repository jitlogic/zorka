package org.apache.pulsar.client.api;

import java.util.Map;

/** Fake of the consumer-side message API. */
public interface Message<T> {

    String getProperty(String name);

    Map<String, String> getProperties();

    String getTopicName();

    int getRedeliveryCount();

    MessageId getMessageId();

    T getValue();
}
