package org.springframework.web.socket.handler;

import org.springframework.web.socket.WebSocketHandler;

/** Test stub under Spring's name. */
public class LoggingWebSocketHandlerDecorator extends WebSocketHandlerDecorator {

    public LoggingWebSocketHandlerDecorator(WebSocketHandler delegate) {
        super(delegate);
    }
}
