package org.springframework.http;

import org.springframework.core.io.buffer.DataBuffer;
import reactor.core.publisher.Flux;

/** Fake of Spring's {@code ReactiveHttpInputMessage}: headers and body. */
public interface ReactiveHttpInputMessage {

    HttpHeaders getHeaders();

    Flux<DataBuffer> getBody();
}
