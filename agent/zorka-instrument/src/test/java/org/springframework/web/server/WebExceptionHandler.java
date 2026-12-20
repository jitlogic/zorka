package org.springframework.web.server;

/** Test stub under Spring's name; the real one returns {@code Mono<Void>}. */
public interface WebExceptionHandler {

    Object handle(ServerWebExchange exchange, Throwable ex);
}
