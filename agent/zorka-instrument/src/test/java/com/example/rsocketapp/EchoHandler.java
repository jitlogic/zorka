package com.example.rsocketapp;

import io.rsocket.Payload;
import io.rsocket.RSocket;
import io.rsocket.util.ByteBufPayload;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The application's responder handler (Spring's {@code MessagingRSocket} in an app): the handler method runs when the
 * responder's subscriber requests, as with Spring's deferred invocation. Data {@code fail} fails, {@code hang} never
 * answers, a stream sends as many items as its data says ({@code ticks}: two, then waits for a cancel). Requests are
 * released after reading.
 */
public final class EchoHandler implements RSocket {

    final List<String> handled = Collections.synchronizedList(new ArrayList<String>());
    final List<String> cancelled = Collections.synchronizedList(new ArrayList<String>());

    /** The handler method: shows in the resumed child Span's Call Tree. */
    public String echo(String data) {
        handled.add(data);
        return "echo " + data;
    }

    private abstract class Answer<T> extends Mono<T> {
        final String data;

        Answer(Payload request) {
            this.data = request.getDataUtf8();
            request.release();
        }

        abstract void answer(CoreSubscriber<? super T> s);

        @Override
        public void subscribe(final CoreSubscriber<? super T> s) {
            s.onSubscribe(new Subscription() {
                private boolean requested;

                @Override
                public void request(long n) {
                    if (!requested) {
                        requested = true;
                        answer(s);
                    }
                }

                @Override
                public void cancel() {
                    cancelled.add(data);
                }
            });
        }
    }

    @Override
    public Mono<Void> fireAndForget(Payload payload) {
        return new Answer<Void>(payload) {
            @Override
            void answer(CoreSubscriber<? super Void> s) {
                echo(data);
                if ("fail".equals(data)) {
                    s.onError(new IllegalArgumentException("fail"));
                } else {
                    s.onComplete();
                }
            }
        };
    }

    @Override
    public Mono<Payload> requestResponse(Payload payload) {
        return new Answer<Payload>(payload) {
            @Override
            void answer(CoreSubscriber<? super Payload> s) {
                String r = echo(data);
                if ("fail".equals(data)) {
                    s.onError(new IllegalArgumentException("fail"));
                } else if (!"hang".equals(data)) {
                    s.onNext(ByteBufPayload.create(r, null));
                    s.onComplete();
                }
            }
        };
    }

    @Override
    public Flux<Payload> requestStream(Payload payload) {
        final Answer<Payload> a = new Answer<Payload>(payload) {
            @Override
            void answer(CoreSubscriber<? super Payload> s) {
                echo(data);
                if ("fail".equals(data)) {
                    s.onError(new IllegalArgumentException("fail"));
                    return;
                }
                int n = "ticks".equals(data) ? 2 : Integer.parseInt(data);
                for (int i = 0; i < n; i++) {
                    s.onNext(ByteBufPayload.create("item " + i, null));
                }
                if (!"ticks".equals(data)) {
                    s.onComplete();
                }
            }
        };
        return new Flux<Payload>() {
            @Override
            public void subscribe(CoreSubscriber<? super Payload> actual) {
                a.subscribe(actual);
            }
        };
    }
}
