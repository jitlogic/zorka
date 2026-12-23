package org.springframework.http.server.reactive;

import org.springframework.http.HttpHeaders;

/** Fake of spring-web's class, the superclass of the servers' own responses. */
public abstract class AbstractServerHttpResponse implements ServerHttpResponse {

    private final HttpHeaders headers = new HttpHeaders();

    @Override
    public HttpHeaders getHeaders() {
        return headers;
    }

    public abstract <T> T getNativeResponse();
}
