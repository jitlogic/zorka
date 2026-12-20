package org.springframework.http.server.reactive;

/** Test stub under Spring's name: {@code getNativeRequest()} gives the server's own request object. */
public abstract class AbstractServerHttpRequest implements ServerHttpRequest {

    private final String path;

    protected AbstractServerHttpRequest(String path) {
        this.path = path;
    }

    @Override
    public String getPath() {
        return path;
    }

    public abstract <T> T getNativeRequest();
}
