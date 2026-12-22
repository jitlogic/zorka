package org.springframework.core.codec;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.util.MimeType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Test stub under Spring's name: each element is one {@code encodeValue} (UTF-8 text), as the real encoder does. */
public class CharSequenceEncoder implements Encoder<CharSequence> {

    @Override
    public List<DataBuffer> encode(Publisher<? extends CharSequence> input, Object bufferFactory,
                                   ResolvableType elementType, MimeType mimeType, Map<String, Object> hints) {
        List<DataBuffer> ret = new ArrayList<DataBuffer>();
        for (Object o : (Iterable<?>) input) {
            ret.add(encodeValue((CharSequence) o, bufferFactory, elementType, mimeType, hints));
        }
        return ret;
    }

    @Override
    public DataBuffer encodeValue(CharSequence value, Object bufferFactory, ResolvableType valueType,
                                  MimeType mimeType, Map<String, Object> hints) {
        return new DefaultDataBuffer(value.toString().getBytes(StandardCharsets.UTF_8));
    }
}
