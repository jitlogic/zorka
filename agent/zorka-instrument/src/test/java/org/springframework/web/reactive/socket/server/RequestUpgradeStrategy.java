package org.springframework.web.reactive.socket.server;

import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.server.ServerWebExchange;

import java.util.function.Supplier;

/** Test stub under Spring's name (the return type is the publisher that ends with the session). */
public interface RequestUpgradeStrategy {

    Object upgrade(ServerWebExchange exchange, WebSocketHandler handler, String subProtocol,
                   Supplier<HandshakeInfo> handshakeInfoFactory);
}
