package com.example.webflux;

import org.springframework.http.server.reactive.ReactorServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import org.springframework.web.server.adapter.DefaultServerWebExchange;
import io.netty.handler.codec.http.HttpResponseStatus;
import reactor.netty.http.server.HttpServerOperations;

/**
 * Like Spring Boot's error handler: writes the status of a {@link StatusException}, 404 for a {@link NotFoundException}
 * (as for {@code @ResponseStatus}), or 500 for any other error when {@code all}; else leaves the error unresolved
 * ({@code null}).
 */
public final class StatusExceptionHandler implements WebExceptionHandler {

    private final boolean all;

    public StatusExceptionHandler(boolean all) {
        this.all = all;
    }

    @Override
    public Object handle(ServerWebExchange exchange, Throwable ex) {
        int status = ex instanceof StatusException ? ((StatusException) ex).getStatusCode().value()
            : ex instanceof NotFoundException ? 404 : all ? 500 : -1;
        if (status < 0) {
            return null;
        }
        Object nat = ((ReactorServerHttpResponse) ((DefaultServerWebExchange) exchange).getResponse())
            .getNativeResponse();
        if (nat instanceof HttpServerOperations) {
            ((HttpServerOperations) nat).status(new HttpResponseStatus(status));
        }
        return "handled";
    }
}
