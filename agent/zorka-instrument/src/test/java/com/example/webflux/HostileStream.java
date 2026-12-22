package com.example.webflux;

import com.jitlogic.zorka.instrument.test.support.InjectedFault;
import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Encoder;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.MimeType;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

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
        public Flux<DataBuffer> encode(final Publisher<?> input, final DataBufferFactory bufferFactory,
                                       final ResolvableType elementType, final MimeType mimeType,
                                       final Map<String, Object> hints) {
            return new Flux<DataBuffer>() {
                @Override
                public void subscribe(CoreSubscriber<? super DataBuffer> actual) {
                    for (Object o : (Iterable<?>) input) {
                        actual.onNext(encodeValue(o, bufferFactory, elementType, mimeType, hints));
                    }
                    actual.onComplete();
                }
            };
        }

        @Override
        public DataBuffer encodeValue(Object value, DataBufferFactory bufferFactory, ResolvableType valueType,
                                      MimeType mimeType, Map<String, Object> hints) {
            if ("fail".equals(value)) {
                throw FAILURE;
            }
            return BUFFER;
        }
    }
}
