package com.jitlogic.zorka.instrument.libs.fake;

/** Stands in for the response of a Spring client request. */
public class FakeClientResponse {

    private final FakeHttpHeaders headers;

    public FakeClientResponse(FakeHttpHeaders headers) {
        this.headers = headers;
    }

    public FakeHttpHeaders getHeaders() {
        return headers;
    }
}
