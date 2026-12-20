package org.springframework.web.server.adapter;

import io.netty.handler.codec.http.HttpResponseStatus;
import org.springframework.http.server.reactive.ReactorServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.observation.ServerRequestObservationContext;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import org.springframework.web.server.WebHandler;
import reactor.netty.http.server.HttpServerOperations;

import java.util.List;

/**
 * Test stub under Spring's name: {@code handle} makes the exchange ({@code createExchange}), runs the web handler,
 * gives an error to the exception handlers in order and an error none resolved to {@code handleUnresolvedError}, which
 * answers 500 (the
 * Framework 6.0 form, or the 6.1+ form with an observation context before the error). The real one is reactive;
 * this one runs synchronously and returns {@code null}.
 */
public class HttpWebHandlerAdapter {

    private final WebHandler delegate;
    private final List<WebExceptionHandler> exceptionHandlers;
    private final boolean observation;

    public HttpWebHandlerAdapter(WebHandler delegate, List<WebExceptionHandler> exceptionHandlers,
                                 boolean observation) {
        this.delegate = delegate;
        this.exceptionHandlers = exceptionHandlers;
        this.observation = observation;
    }

    public Object handle(ServerHttpRequest request, ServerHttpResponse response) {
        ServerWebExchange exchange = createExchange(request, response);
        try {
            delegate.handle(exchange);
        } catch (RuntimeException ex) {
            for (WebExceptionHandler h : exceptionHandlers) {
                if (h.handle(exchange, ex) != null) {
                    return null;
                }
            }
            if (observation) {
                handleUnresolvedError(exchange, new ServerRequestObservationContext(), ex);
            } else {
                handleUnresolvedError(exchange, ex);
            }
        }
        return null;
    }

    protected ServerWebExchange createExchange(ServerHttpRequest request, ServerHttpResponse response) {
        return new DefaultServerWebExchange(request, response);
    }

    private Object handleUnresolvedError(ServerWebExchange exchange, Throwable ex) {
        answer500(exchange);
        return null;
    }

    private Object handleUnresolvedError(ServerWebExchange exchange, ServerRequestObservationContext ctx,
                                         Throwable ex) {
        answer500(exchange);
        return null;
    }

    /** As Spring does for an unresolved error: the response status becomes 500. */
    private static void answer500(ServerWebExchange exchange) {
        Object nat = ((ReactorServerHttpResponse) ((DefaultServerWebExchange) exchange).getResponse())
            .getNativeResponse();
        if (nat instanceof HttpServerOperations) {
            ((HttpServerOperations) nat).status(new HttpResponseStatus(500));
        }
    }
}
