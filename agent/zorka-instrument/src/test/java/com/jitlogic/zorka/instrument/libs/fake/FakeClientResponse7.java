package com.jitlogic.zorka.instrument.libs.fake;

/**
 * Stands in for Spring 7's {@code ClientHttpResponse}: {@code getHeaders()} and {@code getStatusCode()} only
 * ({@code getRawStatusCode()} was removed in Spring 7).
 */
public class FakeClientResponse7 {

    /** Stands in for {@code HttpStatusCode}: {@code value()}. */
    public static class StatusCode {
        private final int value;

        public StatusCode(int value) {
            this.value = value;
        }

        public int value() {
            return value;
        }
    }

    private final FakeHttpHeaders headers;
    private final StatusCode statusCode;

    public FakeClientResponse7(FakeHttpHeaders headers, int status) {
        this.headers = headers;
        this.statusCode = new StatusCode(status);
    }

    public FakeHttpHeaders getHeaders() {
        return headers;
    }

    public StatusCode getStatusCode() {
        return statusCode;
    }
}
