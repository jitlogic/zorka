package org.springframework.core.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.util.MimeType;

import java.util.List;
import java.util.Map;

/**
 * Test stub under Spring's name ({@code WEBFLUX_STREAM_ENCODE} hooks {@code encodeValue} of its implementations): the
 * encode of a body ({@code input} is iterable here, for the fakes) and the encode of one value.
 */
public interface Encoder<T> {

    List<DataBuffer> encode(Publisher<? extends T> input, Object bufferFactory, ResolvableType elementType,
                            MimeType mimeType, Map<String, Object> hints);

    default DataBuffer encodeValue(T value, Object bufferFactory, ResolvableType valueType, MimeType mimeType,
                                   Map<String, Object> hints) {
        throw new UnsupportedOperationException();
    }
}
