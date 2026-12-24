package org.springframework.cloud.gateway.handler;

import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebHandler;

/** Test stub under Spring Cloud Gateway's name: runs the filters of the matched route; here it returns its result. */
public class FilteringWebHandler implements WebHandler {

    private final Object result;

    public FilteringWebHandler(Object result) {
        this.result = result;
    }

    @Override
    public Object handle(ServerWebExchange exchange) {
        return result;
    }
}
