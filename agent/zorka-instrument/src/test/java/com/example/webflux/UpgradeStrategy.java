package com.example.webflux;

import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.server.RequestUpgradeStrategy;
import org.springframework.web.server.ServerWebExchange;

import java.util.function.Supplier;

/**
 * Like Spring's {@code ReactorNettyRequestUpgradeStrategy}: the publisher it returns completes only when the session
 * ends, so here it returns a marker and nothing ends the request.
 */
public final class UpgradeStrategy implements RequestUpgradeStrategy {

    @Override
    public Object upgrade(ServerWebExchange exchange, WebSocketHandler handler, String subProtocol,
                          Supplier<HandshakeInfo> handshakeInfoFactory) {
        return "upgraded";
    }
}
