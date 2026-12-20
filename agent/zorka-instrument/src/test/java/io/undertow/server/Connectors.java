package io.undertow.server;

import com.example.http.TestExchange;

import javax.servlet.Servlet;

/** Test stub under Undertow's name ({@code UNDERTOW_HTTP_2} hooks {@code executeRootHandler}): runs a servlet. */
public class Connectors {

    public static void executeRootHandler(Object handler, Object exchange) {
        TestExchange x = (TestExchange) exchange;
        ((Servlet) handler).service(x.request(), x.response());
    }
}
