package org.springframework.http.server.reactive;

/** Test stub under Spring's name: the request over a Reactor Netty (or any native) request object. */
public class ReactorServerHttpRequest extends AbstractServerHttpRequest {

    private final Object nativeRequest;

    public ReactorServerHttpRequest(Object nativeRequest, String path) {
        super(path);
        this.nativeRequest = nativeRequest;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getNativeRequest() {
        return (T) nativeRequest;
    }
}
