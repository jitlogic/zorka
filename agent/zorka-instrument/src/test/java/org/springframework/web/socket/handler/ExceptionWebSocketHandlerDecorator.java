package org.springframework.web.socket.handler;

import org.apache.commons.logging.Log;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Test stub under Spring's name: catches the delegate's exception and closes the session with
 * {@code SERVER_ERROR} through {@link #tryCloseWithError}, as Spring does.
 */
public class ExceptionWebSocketHandlerDecorator extends WebSocketHandlerDecorator {

    private static final Log logger = new Log() {
        @Override
        public boolean isErrorEnabled() {
            return false;
        }

        @Override
        public void error(Object message, Throwable t) {
        }
    };

    public ExceptionWebSocketHandlerDecorator(WebSocketHandler delegate) {
        super(delegate);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        try {
            getDelegate().afterConnectionEstablished(session);
        } catch (Exception ex) {
            tryCloseWithError(session, ex, logger);
        }
    }

    @Override
    public void handleMessage(WebSocketSession session, WebSocketMessage<?> message) {
        try {
            getDelegate().handleMessage(session, message);
        } catch (Exception ex) {
            tryCloseWithError(session, ex, logger);
        }
    }

    public static void tryCloseWithError(WebSocketSession session, Throwable exception, Log logger) {
        if (logger.isErrorEnabled()) {
            logger.error("Closing session due to exception for " + session, exception);
        }
        if (session.isOpen()) {
            try {
                session.close(CloseStatus.SERVER_ERROR);
            } catch (Throwable ex) {
                // ignore
            }
        }
    }
}
