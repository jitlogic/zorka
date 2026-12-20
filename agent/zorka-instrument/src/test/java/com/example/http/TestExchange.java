package com.example.http;

/** An Undertow-like exchange over a {@link TestRequest} and {@link TestResponse}. Not instrumented. */
public class TestExchange {

    private final TestRequest request;
    private final TestResponse response;

    public TestExchange(TestRequest request, TestResponse response) {
        this.request = request;
        this.response = response;
    }

    public TestRequest request() {
        return request;
    }

    public TestResponse response() {
        return response;
    }

    public String getRequestMethod() {
        return request.getMethod();
    }

    public String getRequestURI() {
        return request.getRequestURI();
    }

    public String getRequestScheme() {
        return request.getScheme();
    }

    public String getHostName() {
        return request.getServerName();
    }

    public int getHostPort() {
        return request.getServerPort();
    }

    public String getProtocol() {
        return request.getProtocol();
    }

    public long getRequestContentLength() {
        return request.getContentLengthLong();
    }

    public int getResponseCode() {
        return response.getStatus();
    }

    public Headers getRequestHeaders() {
        return new Headers(request);
    }

    public Headers getResponseHeaders() {
        return new Headers(null);
    }

    /** {@code HeaderMap}-like view: {@code getFirst}. */
    public static class Headers {
        private final TestRequest req;

        Headers(TestRequest req) {
            this.req = req;
        }

        public String getFirst(String name) {
            return req != null ? req.getHeader(name) : null;
        }
    }
}
