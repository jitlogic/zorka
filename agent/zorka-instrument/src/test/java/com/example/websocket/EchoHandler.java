package com.example.websocket;

import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.List;

/** The app's echo handler: keeps every payload it handled and echoes it. */
public class EchoHandler extends TextWebSocketHandler {

    private final List<Object> seen;

    public EchoHandler(List<Object> seen) {
        this.seen = seen;
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        seen.add(message.getPayload());
        session.sendMessage(new TextMessage("echo:" + message.getPayload()));
    }
}
