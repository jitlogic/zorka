package org.eclipse.jetty.server;

/** Test stub under Jetty 11's name ({@code JETTY_ASYNC_*} hook it): the state of a base request's channel. */
public class HttpChannelState {

    private final Object baseRequest;

    public HttpChannelState(Object baseRequest) {
        this.baseRequest = baseRequest;
    }

    public Object getBaseRequest() {
        return baseRequest;
    }

    protected void completed(Throwable failure) {
        // listeners
    }

    protected void onTimeout() {
        // listeners
    }

    protected void onError(Throwable th) {
        // listeners
    }

    public void asyncError(Throwable failure) {
        // listeners
    }
}
