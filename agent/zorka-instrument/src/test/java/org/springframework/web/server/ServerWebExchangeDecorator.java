package org.springframework.web.server;

import org.springframework.http.server.reactive.ServerHttpRequest;

import java.util.Map;

/** Test stub under Spring's name: wraps another exchange ({@code getDelegate()}), as {@code exchange.mutate()} does. */
public class ServerWebExchangeDecorator implements ServerWebExchange {

    private final ServerWebExchange delegate;

    protected ServerWebExchangeDecorator(ServerWebExchange delegate) {
        this.delegate = delegate;
    }

    public ServerWebExchange getDelegate() {
        return delegate;
    }

    @Override
    public ServerHttpRequest getRequest() {
        return delegate.getRequest();
    }

    @Override
    public Map<String, Object> getAttributes() {
        return delegate.getAttributes();
    }
}
