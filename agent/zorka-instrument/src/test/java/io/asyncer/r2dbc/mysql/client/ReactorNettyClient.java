package io.asyncer.r2dbc.mysql.client;

import io.asyncer.r2dbc.mysql.internal.util.OperatorUtils;
import io.asyncer.r2dbc.mysql.message.server.RowMessage;
import io.asyncer.r2dbc.mysql.message.server.ServerMessage;
import io.r2dbc.spi.R2dbcException;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

/**
 * Fake with the order of calls of 1.0.6 to 1.4.3; the test is the server. A response ends with the first message that
 * is no row: {@code dispose} of the exchangeable, then {@code RequestQueue#run}. A cancel calls {@code dispose}, then
 * the subscriber that goes on reading.
 */
public final class ReactorNettyClient {

    private final RequestQueue requestQueue = new RequestQueue();
    private FluxSink<ServerMessage> responses;
    private boolean connected = true;

    public <T> Flux<T> exchange(final FluxExchangeable<T> exchangeable) {
        return queued(exchangeable, response().handle(exchangeable), () -> {
            exchangeable.dispose();
            requestQueue.run();
        }, exchangeable);
    }

    /** The other way: a message with a handler, no object of its own that ends. */
    public Flux<ServerMessage> exchange(String request) {
        return queued(null, response(), requestQueue, null);
    }

    public boolean isConnected() {
        return connected;
    }

    private Flux<ServerMessage> response() {
        return Flux.create(sink -> responses = sink);
    }

    private <T> Flux<T> queued(final Object exchangeable, final Flux<T> response, final Runnable terminated,
                               final Disposable cancelled) {
        return new Flux<T>() {
            @Override
            public void subscribe(final CoreSubscriber<? super T> actual) {
                if (!connected) {
                    actual.onError(new R2dbcException("closed"));
                    return;
                }
                final Subscription[] running = new Subscription[1];
                final RequestTask<Runnable> task = RequestTask.wrap(exchangeable, actual, () ->
                    OperatorUtils.discardOnCancel(until(response, terminated)).subscribe(new CoreSubscriber<T>() {
                        @Override
                        public void onSubscribe(Subscription s) {
                            running[0] = s;
                        }

                        @Override
                        public void onNext(T t) {
                            actual.onNext(t);
                        }

                        @Override
                        public void onError(Throwable t) {
                            actual.onError(t);
                        }

                        @Override
                        public void onComplete() {
                            actual.onComplete();
                        }
                    }));
                actual.onSubscribe(new Subscription() {
                    @Override
                    public void request(long n) {
                    }

                    @Override
                    public void cancel() {
                        if (running[0] == null) {
                            task.cancelled();
                        } else {
                            if (cancelled != null) {
                                cancelled.dispose();
                            }
                            running[0].cancel();
                        }
                    }
                });
                requestQueue.submit(task);
            }
        };
    }

    /** As {@code takeUntil} and {@code doOnTerminate}: what ends the response. */
    private static <T> Flux<T> until(final Flux<T> response, final Runnable terminated) {
        return new Flux<T>() {
            @Override
            public void subscribe(final CoreSubscriber<? super T> actual) {
                response.subscribe(new CoreSubscriber<T>() {
                    @Override
                    public void onSubscribe(Subscription s) {
                        actual.onSubscribe(s);
                    }

                    @Override
                    public void onNext(T t) {
                        actual.onNext(t);
                        if (!(t instanceof RowMessage)) {
                            terminated.run();
                            actual.onComplete();
                        }
                    }

                    @Override
                    public void onError(Throwable t) {
                        terminated.run();
                        actual.onError(t);
                    }

                    @Override
                    public void onComplete() {
                    }
                });
            }
        };
    }

    /** The server sends a message. */
    public void receive(ServerMessage message) {
        responses.next(message);
    }

    /** The connection is lost. */
    public void lose(R2dbcException e) {
        connected = false;
        drainError(e);
    }

    private void drainError(R2dbcException e) {
        requestQueue.dispose();
        responses.error(e);
    }
}
