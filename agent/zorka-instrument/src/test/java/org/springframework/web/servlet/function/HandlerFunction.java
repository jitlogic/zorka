package org.springframework.web.servlet.function;

/** Test stub under Spring's name. */
public interface HandlerFunction<T> {

    T handle(ServerRequest request);
}
