package org.springframework.core.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.util.MimeType;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Fake of spring-core's {@code StringDecoder}: its per-value {@code decode} returns {@code String}, so the compiler
 * adds the bridge {@code Object decode(DataBuffer, ...)} that Spring's class has too.
 */
public class StringDecoder implements Decoder<String> {

    @Override
    public Flux<String> decode(Publisher<DataBuffer> inputStream, ResolvableType elementType, MimeType mimeType,
                               Map<String, Object> hints) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Mono<String> decodeToMono(Publisher<DataBuffer> inputStream, ResolvableType elementType,
                                     MimeType mimeType, Map<String, Object> hints) {
        throw new UnsupportedOperationException();
    }

    @Override
    public String decode(DataBuffer buffer, ResolvableType targetType, MimeType mimeType, Map<String, Object> hints) {
        return ((DefaultDataBuffer) buffer).consume();
    }
}
