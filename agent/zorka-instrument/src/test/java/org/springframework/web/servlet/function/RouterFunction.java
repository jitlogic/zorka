package org.springframework.web.servlet.function;

import java.util.Optional;

/** Test stub under Spring's name. */
public interface RouterFunction<T> {

    Optional<HandlerFunction<T>> route(ServerRequest request);
}
