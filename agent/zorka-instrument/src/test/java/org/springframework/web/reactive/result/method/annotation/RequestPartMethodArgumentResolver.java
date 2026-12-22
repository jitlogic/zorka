package org.springframework.web.reactive.result.method.annotation;

import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;

/** Fake of WebFlux's {@code RequestPartMethodArgumentResolver}: only the request it makes of one part. */
public final class RequestPartMethodArgumentResolver {

    private RequestPartMethodArgumentResolver() {
    }

    /** @return the request the resolver gives the reader for one part: the part's headers over the real request */
    public static ServerHttpRequest partRequest(ServerHttpRequest request) {
        return new PartServerHttpRequest(request);
    }

    private static class PartServerHttpRequest extends ServerHttpRequestDecorator {

        private final HttpHeaders headers = new HttpHeaders();

        PartServerHttpRequest(ServerHttpRequest delegate) {
            super(delegate);
        }

        @Override
        public HttpHeaders getHeaders() {
            return headers;
        }
    }
}
