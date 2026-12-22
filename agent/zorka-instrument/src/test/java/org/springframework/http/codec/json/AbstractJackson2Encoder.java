package org.springframework.http.codec.json;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Encoder;
import org.springframework.core.codec.Hints;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.util.MimeType;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Fake of spring-web's Jackson 2 encoder base ({@code com.fasterxml.jackson}, every Framework version).
 * {@code encode} runs at subscription: with a non-empty Reactor context the hints are copied by {@code Hints.merge}
 * first. A {@code Mono} value goes through {@code encodeValue}, each {@code Flux} element and each element of a
 * streaming media type through the private {@code encodeStreamingValue} (its Jackson writer arguments are
 * {@code Object} here), which ends a streamed element with a newline; other publishers' elements (iterable test
 * bodies) through {@code encodeValue}. "JSON" is the quoted {@code toString()}. A value equal to {@link #FAIL} fails
 * the encoding.
 */
public class AbstractJackson2Encoder implements Encoder<Object> {

    public static final String FAIL = "fail";

    private static final byte[] NEWLINE = {'\n'};

    /** Entries of the Reactor context the encoding runs in (none: empty). */
    private final Map<String, Object> context;

    /** An encoder that runs in a non-empty Reactor context (as with Spring Boot 3.2+). */
    public AbstractJackson2Encoder() {
        this(Collections.<String, Object>singletonMap("context", "context"));
    }

    protected AbstractJackson2Encoder(Map<String, Object> context) {
        this.context = context;
    }

    @Override
    public Flux<DataBuffer> encode(final Publisher<?> inputStream, final DataBufferFactory bufferFactory,
                                   final ResolvableType elementType, final MimeType mimeType,
                                   final Map<String, Object> hints) {
        return new Flux<DataBuffer>() {
            @Override
            public void subscribe(CoreSubscriber<? super DataBuffer> actual) {
                Map<String, Object> h = context.isEmpty() ? hints
                    : Hints.merge(hints, Hints.CONTEXT_VIEW, context);
                try {
                    List<Object> values = values(inputStream);
                    boolean streaming = mimeType != null && ("x-ndjson".equals(mimeType.getSubtype())
                        || "stream+json".equals(mimeType.getSubtype()));
                    byte[] suffix = streaming ? NEWLINE : new byte[0];
                    for (Object v : values) {
                        actual.onNext(streaming || inputStream instanceof Flux
                            ? encodeStreamingValue(v, bufferFactory, h, null, null, new byte[0], suffix)
                            : encodeValue(v, bufferFactory, elementType, mimeType, h));
                    }
                    actual.onComplete();
                } catch (RuntimeException e) {
                    actual.onError(e);
                }
            }
        };
    }

    @Override
    public DataBuffer encodeValue(Object value, DataBufferFactory bufferFactory, ResolvableType valueType,
                                  MimeType mimeType, Map<String, Object> hints) {
        return bytes(value, bufferFactory, new byte[0]);
    }

    private DataBuffer encodeStreamingValue(Object value, DataBufferFactory bufferFactory, Map<String, Object> hints,
                                            Object sequenceWriter, Object byteArrayBuilder, byte[] prefix,
                                            byte[] suffix) {
        return bytes(value, bufferFactory, suffix);
    }

    private static DataBuffer bytes(Object value, DataBufferFactory bufferFactory, byte[] suffix) {
        if (FAIL.equals(value)) {
            throw new IllegalStateException("cannot encode");
        }
        byte[] json = ("\"" + value + "\"").getBytes(StandardCharsets.UTF_8);
        byte[] b = Arrays.copyOf(json, json.length + suffix.length);
        System.arraycopy(suffix, 0, b, json.length, suffix.length);
        return bufferFactory != null ? bufferFactory.wrap(b) : new DefaultDataBuffer(b);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> values(Publisher<?> p) {
        final List<Object> ret = new ArrayList<Object>();
        if (p instanceof Iterable) {
            ((Iterable<Object>) p).forEach(ret::add);
            return ret;
        }
        CoreSubscriber<Object> s = new CoreSubscriber<Object>() {
            @Override
            public void onSubscribe(org.reactivestreams.Subscription sub) {
            }

            @Override
            public void onNext(Object o) {
                ret.add(o);
            }

            @Override
            public void onError(Throwable t) {
            }

            @Override
            public void onComplete() {
            }
        };
        if (p instanceof Mono) {
            ((Mono<Object>) p).subscribe(s);
        } else {
            ((Flux<Object>) p).subscribe(s);
        }
        return ret;
    }
}
