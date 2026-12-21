package org.apache.pulsar.client.api;

/** Fake of the client's push listener. */
public interface MessageListener<T> {

    void received(Consumer<T> consumer, Message<T> msg);
}
