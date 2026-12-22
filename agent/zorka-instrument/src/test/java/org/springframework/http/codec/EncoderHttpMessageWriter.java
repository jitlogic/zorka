package org.springframework.http.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Encoder;
import org.springframework.http.MediaType;
import org.springframework.http.ReactiveHttpOutputMessage;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;

/**
 * Test stub under Spring's name ({@code WEBFLUX_STREAM_WRITE} hooks the generic {@code write}): the server variant
 * merges its hints into a new map and calls the generic {@code write}, which sets the {@code Content-Type} at once and
 * returns a {@code Mono} that encodes the body with the same hints map when blocked.
 */
public class EncoderHttpMessageWriter {

    private final Encoder<Object> encoder;

    @SuppressWarnings("unchecked")
    public EncoderHttpMessageWriter(Encoder<?> encoder) {
        this.encoder = (Encoder<Object>) encoder;
    }

    public Mono<Void> write(final Publisher<?> inputStream, final ResolvableType elementType, MediaType mediaType,
                            ReactiveHttpOutputMessage message, final Map<String, Object> hints) {
        final MediaType contentType = mediaType;
        if (mediaType != null) {
            message.getHeaders().setContentType(mediaType);
        }
        return new Mono<Void>() {
            @Override
            public void subscribe(CoreSubscriber<? super Void> actual) {
                block();
            }

            @Override
            @SuppressWarnings("unchecked")
            public Void block() {
                encoder.encode((Publisher<Object>) inputStream, null, elementType, contentType, hints);
                return null;
            }
        };
    }

    public Mono<Void> write(Publisher<?> inputStream, ResolvableType actualType, ResolvableType elementType,
                            MediaType mediaType, ServerHttpRequest request, ServerHttpResponse response,
                            Map<String, Object> hints) {
        Map<String, Object> merged = new HashMap<String, Object>(hints);
        merged.put("encodeHint", "server");
        return write(inputStream, elementType, mediaType, response, merged);
    }
}
