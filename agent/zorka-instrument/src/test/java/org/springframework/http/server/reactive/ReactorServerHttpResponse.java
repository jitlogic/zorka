package org.springframework.http.server.reactive;

/** Test stub under Spring's name: the response over a native response object. */
public class ReactorServerHttpResponse extends AbstractServerHttpResponse {

    private final Object nativeResponse;

    public ReactorServerHttpResponse(Object nativeResponse) {
        this.nativeResponse = nativeResponse;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getNativeResponse() {
        return (T) nativeResponse;
    }
}
