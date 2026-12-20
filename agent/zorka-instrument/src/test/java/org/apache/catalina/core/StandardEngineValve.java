package org.apache.catalina.core;

import javax.servlet.Servlet;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;

/** Test stub under Catalina's name ({@code CATALINA_HTTP} hooks {@code invoke}): dispatches to a servlet. */
public class StandardEngineValve {

    private final Servlet servlet;

    public StandardEngineValve(Servlet servlet) {
        this.servlet = servlet;
    }

    public void invoke(Object request, Object response) {
        servlet.service((ServletRequest) request, (ServletResponse) response);
    }
}
