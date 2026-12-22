package org.springframework.http.server.reactive;

/** Test stub under Spring's name: the response over a native response object. */
public class ReactorServerHttpResponse implements ServerHttpResponse {

    private final Object nativeResponse;
    private final org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();

    public ReactorServerHttpResponse(Object nativeResponse) {
        this.nativeResponse = nativeResponse;
    }

    @Override
    public org.springframework.http.HttpHeaders getHeaders() {
        return headers;
    }

    @SuppressWarnings("unchecked")
    public <T> T getNativeResponse() {
        return (T) nativeResponse;
    }
}
