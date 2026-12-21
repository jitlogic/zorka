package org.springframework.web.reactive.function.client;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.reactive.ClientHttpRequest;
import reactor.core.publisher.Mono;

import java.net.URI;

/** Test stub under Spring's name. */
public interface ClientRequest {

    HttpMethod method();

    URI url();

    HttpHeaders headers();

    Mono<Void> writeTo(ClientHttpRequest request, ExchangeStrategies strategies);
}
