package com.example.webflux;

import org.springframework.cloud.gateway.handler.FilteringWebHandler;
import org.springframework.web.reactive.HandlerAdapter;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;
import org.springframework.web.server.WebHandler;

import java.util.Map;

/**
 * Like Spring's {@code DispatcherHandler}: maps the path (one route given by the scenario, {@code {id}} the last
 * segment), puts the best matching pattern into the exchange ({@code PathPattern} for annotated endpoints, a
 * {@code String} for functional ones, as {@code RouterFunctionMapping} does), then runs the handler adapter; no
 * match is a 404 {@link StatusException}. With {@code gateway} in the scenario it is Spring Cloud Gateway's mapping
 * instead: the matched route ({@code gatewayRoute}, none when missing) goes into the exchange, no pattern does, and
 * Gateway's handler gets a mutated exchange ({@code gatewayHostile}: its attributes cannot be read; {@code gatewayFailing}:
 * its attributes read, but {@code getDelegate()} throws an Error, as the unwrapping of {@code http.webExchange} meets it)
 * and returns {@code gateway}.
 */
public final class FakeDispatcher implements WebHandler {

    static final String BEST_MATCHING_PATTERN = "org.springframework.web.reactive.HandlerMapping.bestMatchingPattern";

    static final String GATEWAY_ROUTE = "org.springframework.cloud.gateway.support.ServerWebExchangeUtils.gatewayRoute";

    /** An exchange whose attributes cannot be read. */
    private static final class HostileExchange extends ServerWebExchangeDecorator {
        HostileExchange(ServerWebExchange delegate) {
            super(delegate);
        }

        @Override
        public <T> T getAttribute(String name) {
            throw new IllegalStateException("getAttribute");
        }
    }

    /** An exchange whose attributes read, but whose {@code getDelegate()} throws an Error that is no LinkageError. */
    private static final class FailingExchange extends ServerWebExchangeDecorator {
        FailingExchange(ServerWebExchange delegate) {
            super(delegate);
        }

        @Override
        public ServerWebExchange getDelegate() {
            throw new AssertionError("getDelegate");
        }
    }

    private final Map<String, Object> spec;
    private final Map<String, Object> result;
    private final HandlerAdapter adapter = new FakeHandlerAdapter();

    public FakeDispatcher(Map<String, Object> spec, Map<String, Object> result) {
        this.spec = spec;
        this.result = result;
    }

    @Override
    public Object handle(ServerWebExchange exchange) {
        result.put("exchange", exchange);
        if (spec.get("gateway") != null) {
            return gateway(exchange);
        }
        String route = (String) spec.get("route");
        String path = exchange.getRequest().getPath();
        String prefix = route != null ? route.substring(0, route.lastIndexOf('/') + 1) : null;
        if (route == null || !path.startsWith(prefix)) {
            throw new StatusException(404);
        }
        exchange.getAttributes().put("test.id", path.substring(prefix.length()));
        exchange.getAttributes().put("test.action", String.valueOf(spec.get("action")));
        Object handler;
        if (Boolean.TRUE.equals(spec.get("functional"))) {
            exchange.getAttributes().put(BEST_MATCHING_PATTERN, route);
            handler = (java.util.function.Function<ServerWebExchange, Object>) x -> Actions.run(x, result);
        } else {
            exchange.getAttributes().put(BEST_MATCHING_PATTERN, Boolean.TRUE.equals(spec.get("hostile"))
                ? new Hostile.Pattern() : new FakePathPattern(route));
            handler = Boolean.TRUE.equals(spec.get("springHandler"))
                ? org.springframework.web.method.HandlerMethod.of(ItemsController.class, "item", ServerWebExchange.class)
                : new FakeHandlerMethod(new ItemsController(result), "item");
        }
        Object body = adapter.handle(exchange, handler);
        result.put("body", body);
        return body;
    }

    private Object gateway(ServerWebExchange exchange) {
        if (spec.get("gatewayRoute") != null) {
            exchange.getAttributes().put(GATEWAY_ROUTE, spec.get("gatewayRoute"));
        }
        Object body = new FilteringWebHandler(spec.get("gateway")).handle(
            Boolean.TRUE.equals(spec.get("gatewayHostile")) ? new HostileExchange(exchange)
                : Boolean.TRUE.equals(spec.get("gatewayFailing")) ? new FailingExchange(exchange)
                : new Actions.Mutated(exchange));
        result.put("body", body);
        return body;
    }
}
