package org.springframework.web.socket.sockjs.transport.session;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.net.URI;

/**
 * Test stub under Spring's name: a SockJS session with Spring's private {@code handler} field (the decorated app
 * chain); {@link #delegateMessages} calls it once per message of a SockJS frame, on the calling thread.
 */
public abstract class AbstractSockJsSession implements WebSocketSession {

    private final String id;
    private final WebSocketHandler handler;
    private volatile boolean open = true;

    protected AbstractSockJsSession(String id, WebSocketHandler handler) {
        this.id = id;
        this.handler = handler;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    @Override
    public void sendMessage(WebSocketMessage<?> message) throws IOException {
    }

    @Override
    public void close() throws IOException {
        close(CloseStatus.NORMAL);
    }

    @Override
    public void close(CloseStatus status) throws IOException {
        open = false;
    }

    public void delegateConnectionEstablished() throws Exception {
        handler.afterConnectionEstablished(this);
    }

    public void delegateMessages(String... messages) throws Exception {
        for (String m : messages) {
            handler.handleMessage(this, new TextMessage(m));
        }
    }

    @Override
    public abstract URI getUri();
}
