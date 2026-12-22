package org.springframework.http.server.reactive;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import reactor.core.publisher.Flux;

/** Fake of Spring's {@code ServerHttpRequestDecorator}: delegates, and gives its delegate. */
public class ServerHttpRequestDecorator implements ServerHttpRequest {

    private final ServerHttpRequest delegate;

    public ServerHttpRequestDecorator(ServerHttpRequest delegate) {
        this.delegate = delegate;
    }

    public ServerHttpRequest getDelegate() {
        return delegate;
    }

    @Override
    public String getPath() {
        return delegate.getPath();
    }

    @Override
    public HttpHeaders getHeaders() {
        return delegate.getHeaders();
    }

    @Override
    public Flux<DataBuffer> getBody() {
        return delegate.getBody();
    }
}
