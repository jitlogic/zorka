package org.springframework.http.client.reactive;

import org.springframework.http.HttpHeaders;
import reactor.core.publisher.Mono;

/** Test stub under Spring's name: the reactive client request a {@code ClientRequest} is written into. */
public interface ClientHttpRequest {

    HttpHeaders getHeaders();

    <T> T getNativeRequest();

    /** Commits the request (headers into the native request) when the returned Mono is blocked on. */
    Mono<Void> setComplete();
}
