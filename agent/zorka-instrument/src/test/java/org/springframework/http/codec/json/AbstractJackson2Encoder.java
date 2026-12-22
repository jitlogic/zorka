package org.springframework.http.codec.json;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Encoder;
import org.springframework.core.codec.Hints;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.util.MimeType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Test stub under Spring's name ({@code WEBFLUX_STREAM_JACKSON*} hook {@code encodeStreamingValue} by name): a
 * streaming media type encodes each element with the private {@code encodeStreamingValue} (value, factory, hints,
 * sequence writer, byte builder, separator) and hints merged with the context by {@code Hints.merge}, any other
 * value with {@code encodeValue}. "JSON" here is the quoted
 * {@code toString()}.
 */
public class AbstractJackson2Encoder implements Encoder<Object> {

    private static final byte[] NEWLINE = {'\n'};

    @Override
    public List<DataBuffer> encode(Publisher<?> input, Object bufferFactory, ResolvableType elementType,
                                   MimeType mimeType, Map<String, Object> hints) {
        List<DataBuffer> ret = new ArrayList<DataBuffer>();
        // as the real encode with a non-empty Reactor context (Boot 3.2+): the elements get a merged copy of the hints
        hints = Hints.merge(hints, Hints.CONTEXT_VIEW, "context");
        boolean streaming = mimeType != null && ("x-ndjson".equals(mimeType.getSubtype())
            || "stream+json".equals(mimeType.getSubtype()));
        for (Object o : (Iterable<?>) input) {
            ret.add(streaming ? encodeStreamingValue(o, bufferFactory, hints, null, null, NEWLINE)
                : encodeValue(o, bufferFactory, elementType, mimeType, hints));
        }
        return ret;
    }

    @Override
    public DataBuffer encodeValue(Object value, Object bufferFactory, ResolvableType valueType, MimeType mimeType,
                                  Map<String, Object> hints) {
        return new DefaultDataBuffer(json(value));
    }

    private DataBuffer encodeStreamingValue(Object value, Object bufferFactory, Map<String, Object> hints,
                                            Object sequenceWriter, Object byteArrayBuilder, byte[] separator) {
        byte[] j = json(value);
        byte[] b = new byte[j.length + separator.length];
        System.arraycopy(j, 0, b, 0, j.length);
        System.arraycopy(separator, 0, b, j.length, separator.length);
        return new DefaultDataBuffer(b);
    }

    private static byte[] json(Object value) {
        return ("\"" + value + "\"").getBytes(StandardCharsets.UTF_8);
    }
}
