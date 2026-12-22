package org.springframework.http.codec;

import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Decoder;
import org.springframework.core.codec.Hints;
import org.springframework.http.MediaType;
import org.springframework.http.ReactiveHttpInputMessage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.Map;

/**
 * Fake of spring-web's {@code DecoderHttpMessageReader}: the generic {@code read}/{@code readMono} merge their read
 * hints (none here, so the map stays the same) and call the decoder's publisher form synchronously with that map.
 */
public class DecoderHttpMessageReader<T> {

    private final Decoder<T> decoder;

    public DecoderHttpMessageReader(Decoder<T> decoder) {
        this.decoder = decoder;
    }

    public Flux<T> read(ResolvableType elementType, ReactiveHttpInputMessage message, Map<String, Object> hints) {
        MediaType contentType = message.getHeaders().getContentType();
        return decoder.decode(message.getBody(), elementType, contentType, Hints.merge(hints, getReadHints()));
    }

    public Mono<T> readMono(ResolvableType elementType, ReactiveHttpInputMessage message, Map<String, Object> hints) {
        MediaType contentType = message.getHeaders().getContentType();
        return decoder.decodeToMono(message.getBody(), elementType, contentType, Hints.merge(hints, getReadHints()));
    }

    protected Map<String, Object> getReadHints() {
        return Collections.emptyMap();
    }
}
