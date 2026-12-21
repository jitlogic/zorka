package org.springframework.web.reactive.function.client;

import reactor.core.publisher.Mono;

/** Test stub under Spring's name. */
public interface ExchangeFunction {

    Mono<Object> exchange(ClientRequest request);
}
