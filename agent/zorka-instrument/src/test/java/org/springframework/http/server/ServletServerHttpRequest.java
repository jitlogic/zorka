package org.springframework.http.server;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;

/** Fake of Spring's {@code ServletServerHttpRequest}: the headers of the servlet request. */
public class ServletServerHttpRequest implements HttpInputMessage {

    private final HttpHeaders headers = new HttpHeaders();

    @Override
    public HttpHeaders getHeaders() {
        return headers;
    }
}
