package org.springframework.web.socket;

/** Test stub under Spring's name. */
public interface WebSocketMessage<T> {

    T getPayload();
}
