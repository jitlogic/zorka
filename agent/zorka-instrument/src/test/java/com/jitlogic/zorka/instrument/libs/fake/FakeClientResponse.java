package com.jitlogic.zorka.instrument.libs.fake;

/** Stands in for Spring 5's {@code ClientHttpResponse}: {@code getHeaders()} and {@code getRawStatusCode()}. */
public class FakeClientResponse {

    private final FakeHttpHeaders headers;
    private final int rawStatusCode;

    public FakeClientResponse(FakeHttpHeaders headers, int rawStatusCode) {
        this.headers = headers;
        this.rawStatusCode = rawStatusCode;
    }

    public FakeHttpHeaders getHeaders() {
        return headers;
    }

    public int getRawStatusCode() {
        return rawStatusCode;
    }
}
