package io.netty.handler.codec.http;

/** Test stub under Netty's name: the decoded request head. */
public class HttpRequest {

    private final HttpMethod method;
    private final String uri;
    private final HttpHeaders headers;

    public HttpRequest(String method, String uri, HttpHeaders headers) {
        this.method = new HttpMethod(method);
        this.uri = uri;
        this.headers = headers;
    }

    public HttpMethod method() {
        return method;
    }

    public String uri() {
        return uri;
    }

    public HttpHeaders headers() {
        return headers;
    }
}
