package org.springframework.core.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.util.MimeType;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

/** Fake of spring-core's {@code Decoder}: the publisher forms and the default per-value {@code decode}. */
public interface Decoder<T> {

    Flux<T> decode(Publisher<DataBuffer> inputStream, ResolvableType elementType, MimeType mimeType,
                   Map<String, Object> hints);

    Mono<T> decodeToMono(Publisher<DataBuffer> inputStream, ResolvableType elementType, MimeType mimeType,
                         Map<String, Object> hints);

    default T decode(DataBuffer buffer, ResolvableType targetType, MimeType mimeType, Map<String, Object> hints) {
        throw new UnsupportedOperationException();
    }
}
