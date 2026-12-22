package com.example.websocket;

import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * A native servlet-stack session on a URI, of a server or of a Spring WebSocket client: open until closed, keeps what
 * was sent.
 */
public class FakeSession implements WebSocketSession {

    private final URI uri;
    private final HttpHeaders headers = new HttpHeaders();
    private volatile boolean open = true;
    private volatile CloseStatus closeStatus;
    final List<Object> sent = new ArrayList<Object>();

    public FakeSession(String uri) {
        this(uri, false);
    }

    /** @param client true: a session of Spring's {@code WebSocketClient}, which has only the application's headers */
    public FakeSession(String uri, boolean client) {
        this.uri = URI.create(uri);
        if (client) {
            headers.set("X-App", "1");
        } else {
            headers.set("Upgrade", "websocket");
            headers.set("Sec-WebSocket-Version", "13");
        }
    }

    @Override
    public String getId() {
        return "s1";
    }

    @Override
    public URI getUri() {
        return uri;
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
        return headers;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) {
        sent.add(message.getPayload());
    }

    @Override
    public void close() {
        close(CloseStatus.NORMAL);
    }

    @Override
    public void close(CloseStatus status) {
        open = false;
        closeStatus = status;
    }

    CloseStatus closeStatus() {
        return closeStatus;
    }
}
