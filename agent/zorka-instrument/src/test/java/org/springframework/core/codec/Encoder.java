package org.springframework.core.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.util.MimeType;
import reactor.core.publisher.Flux;

import java.util.Map;

/** Fake of spring-core's {@code Encoder}: {@code encode} and the default per-value {@code encodeValue}. */
public interface Encoder<T> {

    Flux<DataBuffer> encode(Publisher<? extends T> inputStream, DataBufferFactory bufferFactory,
                            ResolvableType elementType, MimeType mimeType, Map<String, Object> hints);

    default DataBuffer encodeValue(T value, DataBufferFactory bufferFactory, ResolvableType valueType,
                                   MimeType mimeType, Map<String, Object> hints) {
        throw new UnsupportedOperationException();
    }
}
