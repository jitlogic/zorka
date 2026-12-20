package org.springframework.web.reactive;

import org.springframework.web.server.ServerWebExchange;

/** Test stub under Spring's name; the real one returns {@code Mono<HandlerResult>}. */
public interface HandlerAdapter {

    boolean supports(Object handler);

    Object handle(ServerWebExchange exchange, Object handler);
}
