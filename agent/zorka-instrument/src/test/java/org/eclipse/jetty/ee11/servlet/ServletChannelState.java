package org.eclipse.jetty.ee11.servlet;

import com.example.http.AsyncRequest;

/** Test stub under Jetty 12's name ({@code JETTY12_ASYNC_*} hook it): the async state of a channel's request. */
public class ServletChannelState {

    private final Object channel;
    private final AsyncRequest request;

    public ServletChannelState(Object channel, AsyncRequest request) {
        this.channel = channel;
        this.request = request;
    }

    public Object getServletChannel() {
        return channel;
    }

    /** As Jetty: the application starts async processing on the request thread ({@code JETTY12_ASYNC_START}). */
    public void startAsync(Object event) {
        request.asyncStarted(true);
    }

    public boolean isAsyncStarted() {
        return request.isAsyncStarted();
    }

    protected void completed(Throwable failure) {
        // listeners
    }

    protected void onTimeout() {
        // listeners
    }

    protected boolean onError(Throwable th) {
        return true;
    }

    public void asyncError(Throwable failure) {
        // listeners
    }
}
