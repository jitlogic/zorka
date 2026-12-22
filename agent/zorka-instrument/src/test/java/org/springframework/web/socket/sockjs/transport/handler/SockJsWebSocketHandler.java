package org.springframework.web.socket.sockjs.transport.handler;

import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.sockjs.transport.session.WebSocketServerSockJsSession;

/**
 * Test stub under Spring's name: what the container calls for the SockJS WebSocket transport, with the native
 * session; not a decorator: it reaches the app chain through its private {@code sockJsSession}.
 */
public class SockJsWebSocketHandler extends TextWebSocketHandler {

    private final WebSocketServerSockJsSession sockJsSession;

    public SockJsWebSocketHandler(WebSocketServerSockJsSession sockJsSession) {
        this.sockJsSession = sockJsSession;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession wsSession) throws Exception {
        sockJsSession.initializeDelegateSession(wsSession);
    }

    @Override
    public void handleTextMessage(WebSocketSession wsSession, TextMessage message) throws Exception {
        sockJsSession.handleMessage(message, wsSession);
    }
}
