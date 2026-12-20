package org.springframework.web.server;

import org.springframework.http.server.reactive.ServerHttpRequest;

import java.util.Map;

/** Test stub under Spring's name. */
public interface ServerWebExchange {

    ServerHttpRequest getRequest();

    Map<String, Object> getAttributes();

    @SuppressWarnings("unchecked")
    default <T> T getAttribute(String name) {
        return (T) getAttributes().get(name);
    }
}
