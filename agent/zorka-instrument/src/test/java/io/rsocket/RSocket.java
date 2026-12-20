package io.rsocket;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Fake of rsocket-core's {@code RSocket}: the three interactions the {@code rsocket} Probes cover. */
public interface RSocket {
    Mono<Void> fireAndForget(Payload payload);

    Mono<Payload> requestResponse(Payload payload);

    Flux<Payload> requestStream(Payload payload);
}
