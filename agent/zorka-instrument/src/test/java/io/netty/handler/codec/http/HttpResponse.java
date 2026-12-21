package io.netty.handler.codec.http;

/** Test stub under Netty's name: the decoded response head. */
public class HttpResponse {

    private final HttpResponseStatus status;
    private final HttpVersion version;
    private final HttpHeaders headers;

    public HttpResponse(int status, String version, HttpHeaders headers) {
        this.status = new HttpResponseStatus(status);
        this.version = new HttpVersion(version);
        this.headers = headers != null ? headers : new HttpHeaders(null);
    }

    public HttpResponseStatus status() {
        return status;
    }

    public HttpVersion protocolVersion() {
        return version;
    }

    public HttpHeaders headers() {
        return headers;
    }
}
