package org.springframework.http.codec.json;

import org.reactivestreams.Publisher;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.Decoder;
import org.springframework.core.codec.Hints;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBuffer;
import org.springframework.util.MimeType;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Fake of spring-web's Jackson 2 decoder base: {@code decodeToMono} runs at subscription, copies the hints with
 * {@code Hints.merge} under a non-empty Reactor context ({@link #context}), joins the body and calls the per-value
 * {@code decode(DataBuffer, ...)}; {@code decode(Publisher, ...)} tokenizes with no per-value call. A body
 * {@code fail} fails the decoding.
 */
public abstract class AbstractJackson2Decoder implements Decoder<Object> {

    private final Map<String, Object> context;

    protected AbstractJackson2Decoder(Map<String, Object> context) {
        this.context = context;
    }

    @Override
    public Flux<Object> decode(final Publisher<DataBuffer> inputStream, ResolvableType elementType,
                               MimeType mimeType, Map<String, Object> hints) {
        return new Flux<Object>() {
            @Override
            public void subscribe(final CoreSubscriber<? super Object> actual) {
                DataBuffer b = join(inputStream);
                actual.onNext(((DefaultDataBuffer) b).consume());
                actual.onComplete();
            }
        };
    }

    @Override
    public Mono<Object> decodeToMono(final Publisher<DataBuffer> inputStream, final ResolvableType elementType,
                                     final MimeType mimeType, final Map<String, Object> hints) {
        return new Mono<Object>() {
            @Override
            public void subscribe(CoreSubscriber<? super Object> actual) {
                Map<String, Object> h = context.isEmpty() ? hints
                    : Hints.merge(hints, "reactor.util.context.ContextView", context);
                try {
                    actual.onNext(decode(join(inputStream), elementType, mimeType, h));
                    actual.onComplete();
                } catch (RuntimeException e) {
                    actual.onError(e);
                }
            }

            @Override
            public Object block() {
                final Object[] ret = new Object[2];
                subscribe(new CoreSubscriber<Object>() {
                    @Override
                    public void onSubscribe(org.reactivestreams.Subscription s) {
                    }

                    @Override
                    public void onNext(Object o) {
                        ret[0] = o;
                    }

                    @Override
                    public void onError(Throwable t) {
                        ret[1] = t;
                    }

                    @Override
                    public void onComplete() {
                    }
                });
                if (ret[1] instanceof RuntimeException) {
                    throw (RuntimeException) ret[1];
                }
                return ret[0];
            }
        };
    }

    @Override
    public Object decode(DataBuffer buffer, ResolvableType targetType, MimeType mimeType, Map<String, Object> hints) {
        String s = ((DefaultDataBuffer) buffer).consume();
        if ("fail".equals(s)) {
            throw new IllegalArgumentException("malformed JSON");
        }
        return s;
    }

    @SuppressWarnings("unchecked")
    private static DataBuffer join(Publisher<DataBuffer> p) {
        final DataBuffer[] last = new DataBuffer[1];
        ((Flux<DataBuffer>) (Publisher<?>) p).subscribe(new CoreSubscriber<DataBuffer>() {
            @Override
            public void onSubscribe(org.reactivestreams.Subscription s) {
            }

            @Override
            public void onNext(DataBuffer b) {
                last[0] = b;
            }

            @Override
            public void onError(Throwable t) {
            }

            @Override
            public void onComplete() {
            }
        });
        return last[0];
    }
}
