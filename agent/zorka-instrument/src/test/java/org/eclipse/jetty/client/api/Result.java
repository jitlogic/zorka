package org.eclipse.jetty.client.api;

/** Test stand-in for Jetty 11's {@code Result}. */
public class Result {
    private final Request request;
    private final Response response;
    private final Throwable failure;

    public Result(Request request, Response response, Throwable failure) {
        this.request = request;
        this.response = response;
        this.failure = failure;
    }

    public Request getRequest() {
        return request;
    }

    public Response getResponse() {
        return response;
    }

    public Throwable getFailure() {
        return failure;
    }
}
