package org.springframework.web.reactive.socket;

/** Test stub under Spring's name: a reactive WebSocket session. */
public interface WebSocketSession {

    String getId();

    HandshakeInfo getHandshakeInfo();

    boolean isOpen();
}
