package org.eclipse.jetty.server;

/** Test stub under Jetty 11's name ({@code JETTY_ASYNC_ABORT} hooks {@code abort}): the channel of a base request. */
public class HttpChannel {

    private final Object request;

    public HttpChannel(Object request) {
        this.request = request;
    }

    public Object getRequest() {
        return request;
    }

    /** As Jetty's, after a response write failed: aborts the response and closes the connection. */
    public void abort(Throwable failure) {
        // the transport
    }
}
