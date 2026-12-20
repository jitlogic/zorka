package org.eclipse.jetty.servlet;

import javax.servlet.Servlet;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;

/** Test stub under Jetty's name ({@code JETTY_HTTP} hooks {@code doHandle}): dispatches to a servlet. */
public class ServletHandler {

    private final Servlet servlet;

    public ServletHandler(Servlet servlet) {
        this.servlet = servlet;
    }

    public void doHandle(String target, Object baseRequest, Object request, Object response) {
        servlet.service((ServletRequest) request, (ServletResponse) response);
    }
}
