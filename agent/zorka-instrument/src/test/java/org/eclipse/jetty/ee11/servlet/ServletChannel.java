package org.eclipse.jetty.ee11.servlet;

import javax.servlet.Servlet;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;

/**
 * Test stub under Jetty 12's name ({@code JETTY12_HTTP} hooks {@code handle}, {@code JETTY12_ASYNC_RESUME}
 * {@code dispatchAsync}): one request's channel. {@code handle()} dispatches to the servlet, makes an async dispatch
 * ({@link #asyncDispatch}) or only runs a completion ({@link #completionOnly}), then runs {@link #after} (a
 * completion inside the call).
 */
public class ServletChannel {

    private final Servlet servlet;
    private final Object contextRequest;
    private final Object response;
    private Object state;
    private volatile boolean asyncDispatch;
    private volatile boolean completionOnly;
    private volatile Runnable after;

    public ServletChannel(Servlet servlet, Object contextRequest, Object response) {
        this.servlet = servlet;
        this.contextRequest = contextRequest;
        this.response = response;
    }

    public void state(Object state, boolean asyncDispatch, boolean completionOnly, Runnable after) {
        this.state = state;
        this.asyncDispatch = asyncDispatch;
        this.completionOnly = completionOnly;
        this.after = after;
    }

    public Object getServletContextRequest() {
        return contextRequest;
    }

    public Object getServletContextResponse() {
        return response;
    }

    public Object getServletRequestState() {
        return state;
    }

    public void handle() {
        if (asyncDispatch) {
            dispatchAsync();
        } else if (!completionOnly) {
            servlet.service((ServletRequest) contextRequest, (ServletResponse) response);
        }
        if (after != null) {
            after.run();
        }
    }

    public void dispatchAsync() {
        servlet.service((ServletRequest) contextRequest, (ServletResponse) response);
    }
}
