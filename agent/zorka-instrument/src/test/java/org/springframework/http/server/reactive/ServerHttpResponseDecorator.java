package org.springframework.http.server.reactive;

import org.springframework.http.HttpHeaders;

/** Test stub under Spring's name: wraps a response ({@code getDelegate()}), as security or logging filters do. */
public class ServerHttpResponseDecorator implements ServerHttpResponse {

    private final ServerHttpResponse delegate;

    public ServerHttpResponseDecorator(ServerHttpResponse delegate) {
        this.delegate = delegate;
    }

    public ServerHttpResponse getDelegate() {
        return delegate;
    }

    @Override
    public HttpHeaders getHeaders() {
        return delegate.getHeaders();
    }
}
