package org.springframework.web.socket;

import org.springframework.http.HttpHeaders;

import java.io.IOException;
import java.net.URI;

/** Test stub under Spring's name: a servlet-stack WebSocket session. */
public interface WebSocketSession {

    String getId();

    URI getUri();

    /** Server: the headers of the handshake request; client: those the application gave, without {@code Sec-*}. */
    HttpHeaders getHandshakeHeaders();

    boolean isOpen();

    void sendMessage(WebSocketMessage<?> message) throws IOException;

    void close() throws IOException;

    void close(CloseStatus status) throws IOException;
}
