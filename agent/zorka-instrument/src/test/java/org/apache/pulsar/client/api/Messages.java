package org.apache.pulsar.client.api;

/** Fake of a batch of received messages: an {@code Iterable} with a size, no {@code Collection}. */
public interface Messages<T> extends Iterable<Message<T>> {

    int size();
}
