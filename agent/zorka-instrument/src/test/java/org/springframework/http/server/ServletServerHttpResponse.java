package org.springframework.http.server;

import org.springframework.http.HttpHeaders;

/** Fake of Spring's {@code ServletServerHttpResponse}: headers a converter sets. */
public class ServletServerHttpResponse {

    private final HttpHeaders headers = new HttpHeaders();

    public HttpHeaders getHeaders() {
        return headers;
    }
}
