package org.springframework.http.server.reactive;

/** Test stub under Spring's name: the response over a native response object. */
public class ReactorServerHttpResponse implements ServerHttpResponse {

    private final Object nativeResponse;

    public ReactorServerHttpResponse(Object nativeResponse) {
        this.nativeResponse = nativeResponse;
    }

    @SuppressWarnings("unchecked")
    public <T> T getNativeResponse() {
        return (T) nativeResponse;
    }
}
