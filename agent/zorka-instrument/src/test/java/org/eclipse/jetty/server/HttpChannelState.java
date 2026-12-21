package org.eclipse.jetty.server;

/** Test stub under Jetty 11's name ({@code JETTY_ASYNC_*} hook it): the state of a base request's channel. */
public class HttpChannelState {

    private final Object baseRequest;
    private volatile boolean sendError;

    public HttpChannelState(Object baseRequest) {
        this.baseRequest = baseRequest;
    }

    public Object getBaseRequest() {
        return baseRequest;
    }

    /** As Jetty 11: true from {@code sendError} until the channel takes the SEND_ERROR action. */
    public boolean isSendError() {
        return sendError;
    }

    /** Test control of {@link #isSendError}. */
    public void setSendError(boolean sendError) {
        this.sendError = sendError;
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
