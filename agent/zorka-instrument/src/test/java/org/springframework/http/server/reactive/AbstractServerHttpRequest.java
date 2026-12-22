package org.springframework.http.server.reactive;

/** Test stub under Spring's name: {@code getNativeRequest()} gives the server's own request object. */
public abstract class AbstractServerHttpRequest implements ServerHttpRequest {

    private final String path;
    private final org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
    private volatile reactor.core.publisher.Flux<org.springframework.core.io.buffer.DataBuffer> body;

    protected AbstractServerHttpRequest(String path) {
        this.path = path;
    }

    @Override
    public String getPath() {
        return path;
    }

    @Override
    public org.springframework.http.HttpHeaders getHeaders() {
        return headers;
    }

    @Override
    public reactor.core.publisher.Flux<org.springframework.core.io.buffer.DataBuffer> getBody() {
        return body;
    }

    /** Sets the body the request's {@link #getBody()} gives (tests only). */
    public void setBody(reactor.core.publisher.Flux<org.springframework.core.io.buffer.DataBuffer> body) {
        this.body = body;
    }

    public abstract <T> T getNativeRequest();
}
