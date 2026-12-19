package com.jitlogic.zorka.instrument.libs.fake;

/** Stands in for Spring's {@code AbstractClientHttpRequest} (connection, headers, method). */
public class FakeClientRequest {

    private final FakeClientConnection connection;
    private final FakeHttpHeaders headers;
    private final String method;

    public FakeClientRequest(FakeClientConnection connection, FakeHttpHeaders headers, String method) {
        this.connection = connection;
        this.headers = headers;
        this.method = method;
    }

    public FakeClientConnection getConnection() {
        return connection;
    }

    public FakeHttpHeaders getHeaders() {
        return headers;
    }

    public String getMethod() {
        return method;
    }
}
