package org.eclipse.jetty.client.transport;

import org.eclipse.jetty.client.Response;
import org.eclipse.jetty.http.HttpVersion;

/** Test stand-in for Jetty 12's {@code HttpResponse} (also the {@code ContentResponse} of a sync send). */
public class HttpResponse implements Response {
    private final int status;
    private final HttpVersion version;

    public HttpResponse(int status, HttpVersion version) {
        this.status = status;
        this.version = version;
    }

    @Override
    public int getStatus() {
        return status;
    }

    @Override
    public HttpVersion getVersion() {
        return version;
    }
}
