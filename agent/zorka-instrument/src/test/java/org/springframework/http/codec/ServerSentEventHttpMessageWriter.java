package org.springframework.http.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Encoder;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.http.MediaType;
import org.springframework.http.ReactiveHttpOutputMessage;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Test stub under Spring's name ({@code WEBFLUX_STREAM_SSE} hooks the generic {@code write},
 * {@code WEBFLUX_STREAM_EVENT} the private {@code encodeEvent}): the server variant merges its hints into a new map
 * and calls the generic {@code write}; the returned {@code Mono}, when blocked, encodes each element in one
 * {@code encodeEvent} call with that map: {@code String} data inline as text, other data with the encoder's
 * {@code encodeValue}, the field markup and the event end as text of their own.
 */
public class ServerSentEventHttpMessageWriter {

    private final Encoder<Object> encoder;

    @SuppressWarnings("unchecked")
    public ServerSentEventHttpMessageWriter(Encoder<?> encoder) {
        this.encoder = (Encoder<Object>) encoder;
    }

    public Mono<Void> write(final Publisher<?> input, final ResolvableType elementType, final MediaType mediaType,
                            ReactiveHttpOutputMessage message, final Map<String, Object> hints) {
        message.getHeaders().setContentType(MediaType.valueOf("text/event-stream"));
        return new Mono<Void>() {
            @Override
            public void subscribe(CoreSubscriber<? super Void> actual) {
                block();
            }

            @Override
            public Void block() {
                encode(input, elementType, mediaType, hints);
                return null;
            }
        };
    }

    public Mono<Void> write(Publisher<?> input, ResolvableType actualType, ResolvableType elementType,
                            MediaType mediaType, ServerHttpRequest request, ServerHttpResponse response,
                            Map<String, Object> hints) {
        Map<String, Object> merged = new HashMap<String, Object>(hints);
        merged.put("writeHint", "server");
        return write(input, elementType, mediaType, response, merged);
    }

    private List<Object> encode(Publisher<?> input, ResolvableType dataType, MediaType mediaType,
                                Map<String, Object> hints) {
        List<Object> ret = new ArrayList<Object>();
        for (Object data : (Iterable<?>) input) {
            ret.add(encodeEvent(new StringBuilder("id:1\n"), data, dataType, mediaType, null, hints));
        }
        return ret;
    }

    private List<DataBuffer> encodeEvent(CharSequence markup, Object data, ResolvableType dataType,
                                         MediaType mediaType, DataBufferFactory factory, Map<String, Object> hints) {
        List<DataBuffer> ret = new ArrayList<DataBuffer>();
        if (data instanceof String) {
            ret.add(encodeText(markup + "data:" + data + "\n\n"));
            return ret;
        }
        ret.add(encodeText(markup + "data:"));
        ret.add(encoder.encodeValue(data, factory, dataType, mediaType, hints));
        ret.add(encodeText("\n\n"));
        return ret;
    }

    private DataBuffer encodeText(CharSequence text) {
        return new DefaultDataBuffer(text.toString().getBytes(StandardCharsets.UTF_8));
    }
}
