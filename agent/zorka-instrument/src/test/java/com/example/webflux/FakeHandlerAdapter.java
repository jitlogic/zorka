package com.example.webflux;

import org.springframework.web.reactive.HandlerAdapter;
import org.springframework.web.server.ServerWebExchange;

import java.lang.reflect.InvocationTargetException;
import java.util.function.Function;

/** Runs a {@link FakeHandlerMethod} (annotated endpoint) or a {@code Function} (functional endpoint). */
public final class FakeHandlerAdapter implements HandlerAdapter {

    @Override
    public boolean supports(Object handler) {
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Object handle(ServerWebExchange exchange, Object handler) {
        if (handler instanceof FakeHandlerMethod) {
            FakeHandlerMethod hm = (FakeHandlerMethod) handler;
            try {
                return hm.getMethod().invoke(hm.getBean(), exchange);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof RuntimeException) {
                    throw (RuntimeException) e.getCause();
                }
                throw new IllegalStateException(e.getCause());
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        if (handler instanceof org.springframework.web.method.HandlerMethod) {
            return "spring";
        }
        return ((Function<ServerWebExchange, Object>) handler).apply(exchange);
    }
}
