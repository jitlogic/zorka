package org.springframework.core.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.util.MimeType;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Test stub under Spring's name: each element is one {@code encodeValue} (UTF-8 text), as the real encoder does. */
public class CharSequenceEncoder implements Encoder<CharSequence> {

    @Override
    public Flux<DataBuffer> encode(final Publisher<? extends CharSequence> input, final DataBufferFactory bufferFactory,
                                   final ResolvableType elementType, final MimeType mimeType,
                                   final Map<String, Object> hints) {
        return new Flux<DataBuffer>() {
            @Override
            public void subscribe(CoreSubscriber<? super DataBuffer> actual) {
                for (Object o : (Iterable<?>) input) {
                    actual.onNext(encodeValue((CharSequence) o, bufferFactory, elementType, mimeType, hints));
                }
                actual.onComplete();
            }
        };
    }

    @Override
    public DataBuffer encodeValue(CharSequence value, DataBufferFactory bufferFactory, ResolvableType valueType,
                                  MimeType mimeType, Map<String, Object> hints) {
        return new DefaultDataBuffer(value.toString().getBytes(StandardCharsets.UTF_8));
    }
}
