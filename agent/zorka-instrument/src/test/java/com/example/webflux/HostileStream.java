package com.example.webflux;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Encoder;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.MimeType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Application objects that fail every access of the {@code WEBFLUX_STREAM_*} Probes. */
public final class HostileStream {

    private HostileStream() {
    }

    /** Response headers whose content type cannot be read. */
    public static final class Headers extends HttpHeaders {
        @Override
        public MediaType getContentType() {
            throw new InjectedFault("Headers.getContentType");
        }
    }

    /** A buffer whose size cannot be read. */
    public static final class Buffer implements DataBuffer {
        @Override
        public int readableByteCount() {
            throw new InjectedFault("Buffer.readableByteCount");
        }
    }

    /** SSE data whose every read fails. */
    public static final class Text implements CharSequence {
        @Override
        public int length() {
            throw new InjectedFault("Text.length");
        }

        @Override
        public char charAt(int index) {
            throw new InjectedFault("Text.charAt");
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            throw new InjectedFault("Text.subSequence");
        }

        @Override
        public String toString() {
            throw new InjectedFault("Text.toString");
        }
    }

    /** Encodes every value into {@link #BUFFER}, or throws {@link #FAILURE} for the value {@code "fail"}. */
    public static final class HostileEncoder implements Encoder<Object> {

        public static final DataBuffer BUFFER = new Buffer();
        public static final IllegalStateException FAILURE = new IllegalStateException("encode failed");

        @Override
        public List<DataBuffer> encode(Publisher<?> input, Object bufferFactory, ResolvableType elementType,
                                       MimeType mimeType, Map<String, Object> hints) {
            List<DataBuffer> ret = new ArrayList<DataBuffer>();
            for (Object o : (Iterable<?>) input) {
                ret.add(encodeValue(o, bufferFactory, elementType, mimeType, hints));
            }
            return ret;
        }

        @Override
        public DataBuffer encodeValue(Object value, Object bufferFactory, ResolvableType valueType,
                                      MimeType mimeType, Map<String, Object> hints) {
            if ("fail".equals(value)) {
                throw FAILURE;
            }
            return BUFFER;
        }
    }
}
