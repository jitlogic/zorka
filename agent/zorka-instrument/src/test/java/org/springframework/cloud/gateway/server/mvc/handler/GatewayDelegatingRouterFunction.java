package org.springframework.cloud.gateway.server.mvc.handler;

import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerRequest;

import java.util.Optional;

/** Test stub under Spring Cloud Gateway's name: a route of Gateway Server MVC with its id. */
public class GatewayDelegatingRouterFunction<T> implements RouterFunction<T> {

    private final RouterFunction<T> delegate;
    private final String routeId;

    public GatewayDelegatingRouterFunction(RouterFunction<T> delegate, String routeId) {
        this.delegate = delegate;
        this.routeId = routeId;
    }

    @Override
    public Optional<HandlerFunction<T>> route(ServerRequest request) {
        return delegate.route(request);
    }
}
