package org.springframework.web.socket.handler;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

/** Test stub under Spring's name: delegates every callback. */
public class WebSocketHandlerDecorator implements WebSocketHandler {

    private final WebSocketHandler delegate;

    public WebSocketHandlerDecorator(WebSocketHandler delegate) {
        this.delegate = delegate;
    }

    public WebSocketHandler getDelegate() {
        return delegate;
    }

    public WebSocketHandler getLastHandler() {
        WebSocketHandler result = delegate;
        while (result instanceof WebSocketHandlerDecorator) {
            result = ((WebSocketHandlerDecorator) result).getDelegate();
        }
        return result;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        delegate.afterConnectionEstablished(session);
    }

    @Override
    public void handleMessage(WebSocketSession session, WebSocketMessage<?> message) throws Exception {
        delegate.handleMessage(session, message);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        delegate.handleTransportError(session, exception);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) throws Exception {
        delegate.afterConnectionClosed(session, closeStatus);
    }

    @Override
    public boolean supportsPartialMessages() {
        return delegate.supportsPartialMessages();
    }
}
