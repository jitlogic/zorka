package org.springframework.http.client.reactive;

import org.springframework.http.HttpMethod;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.util.function.Function;

/** Test stub under Spring's name: the connector a {@code DefaultExchangeFunction} connects through. */
public interface ClientHttpConnector {

    Mono<Object> connect(HttpMethod method, URI uri, Function<? super ClientHttpRequest, Mono<Void>> callback);
}
