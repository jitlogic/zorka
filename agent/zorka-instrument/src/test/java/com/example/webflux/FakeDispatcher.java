package com.example.webflux;

import org.springframework.web.reactive.HandlerAdapter;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebHandler;

import java.util.Map;

/**
 * Like Spring's {@code DispatcherHandler}: maps the path (one route given by the scenario, {@code {id}} the last
 * segment), puts the best matching pattern into the exchange ({@code PathPattern} for annotated endpoints, a
 * {@code String} for functional ones, as {@code RouterFunctionMapping} does), then runs the handler adapter; no
 * match is a 404 {@link StatusException}.
 */
public final class FakeDispatcher implements WebHandler {

    static final String BEST_MATCHING_PATTERN = "org.springframework.web.reactive.HandlerMapping.bestMatchingPattern";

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
}
