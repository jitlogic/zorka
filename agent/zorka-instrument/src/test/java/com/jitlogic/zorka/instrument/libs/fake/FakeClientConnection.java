package com.jitlogic.zorka.instrument.libs.fake;

/** Stands in for the connection of an {@code AbstractClientHttpRequest} (requestUri, status). */
public class FakeClientConnection {

    private final String requestUri;
    private final int status;

    public FakeClientConnection(String requestUri, int status) {
        this.requestUri = requestUri;
        this.status = status;
    }

    public String getRequestUri() {
        return requestUri;
    }

    public int getStatus() {
        return status;
    }
}
