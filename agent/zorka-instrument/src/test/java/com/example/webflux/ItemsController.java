package com.example.webflux;

import org.springframework.web.server.ServerWebExchange;

import java.util.Map;

/** The controller: what each action does is in the exchange attribute {@code test.action}. */
public class ItemsController {

    private final Map<String, Object> result;

    public ItemsController(Map<String, Object> result) {
        this.result = result;
    }

    public Object item(ServerWebExchange exchange) {
        return Actions.run(exchange, result);
    }
}
