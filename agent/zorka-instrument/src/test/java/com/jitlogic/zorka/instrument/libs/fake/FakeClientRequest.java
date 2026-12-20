package com.jitlogic.zorka.instrument.libs.fake;

import java.net.URI;

/** Stands in for Spring 5's {@code AbstractClientHttpRequest}: only {@code getURI()}, {@code getHeaders()}, {@code getMethod()}. */
public class FakeClientRequest {

    private final URI uri;
    private final FakeHttpHeaders headers;
    private final String method;

    public FakeClientRequest(String uri, FakeHttpHeaders headers, String method) {
        this.uri = URI.create(uri);
        this.headers = headers;
        this.method = method;
    }

    public URI getURI() {
        return uri;
    }

    public FakeHttpHeaders getHeaders() {
        return headers;
    }

    public String getMethod() {
        return method;
    }
}
