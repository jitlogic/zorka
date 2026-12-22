package org.springframework.messaging;

/** Test stub under Spring's name. */
public interface Message<T> {

    T getPayload();

    MessageHeaders getHeaders();
}
