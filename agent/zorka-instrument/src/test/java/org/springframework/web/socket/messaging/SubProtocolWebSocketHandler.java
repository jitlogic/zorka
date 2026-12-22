package org.springframework.web.socket.messaging;

import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.util.List;
import java.util.function.Consumer;

/**
 * Test stub under Spring's name: the innermost handler of a STOMP endpoint; hands every frame to the inbound
 * channel (here a consumer of the frame text), as Spring sends it to {@code clientInboundChannel}.
 */
public class SubProtocolWebSocketHandler extends AbstractWebSocketHandler {

    private final Consumer<String> clientInboundChannel;

    public SubProtocolWebSocketHandler(Consumer<String> clientInboundChannel) {
        this.clientInboundChannel = clientInboundChannel;
    }

    @Override
    public void handleMessage(WebSocketSession session, WebSocketMessage<?> message) {
        clientInboundChannel.accept(String.valueOf(message.getPayload()));
    }

    /** Frames handed to a list. */
    public static SubProtocolWebSocketHandler into(final List<String> frames) {
        return new SubProtocolWebSocketHandler(frames::add);
    }
}
