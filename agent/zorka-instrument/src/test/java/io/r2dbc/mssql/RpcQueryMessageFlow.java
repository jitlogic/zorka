package io.r2dbc.mssql;

import io.r2dbc.mssql.client.Client;
import io.r2dbc.mssql.codec.Codecs;
import io.r2dbc.mssql.message.Message;
import io.r2dbc.mssql.message.token.ErrorToken;
import io.r2dbc.mssql.util.Operators;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.ArrayDeque;
import java.util.Queue;

/** Fake of the flows of the procedure calls. */
final class RpcQueryMessageFlow {

    /** The cursors whose result is complete only when the test says so. */
    static final Queue<OnCursorComplete> CURSORS = new ArrayDeque<OnCursorComplete>();

    static Flux<Message> exchange(Client client, String query, Binding binding) {
        return messages(client);
    }

    static Flux<Message> exchange(Client client, Codecs codecs, String query, int fetchSize) {
        return messages(client);
    }

    static Flux<Message> exchange(PreparedStatementCache cache, Client client, Codecs codecs, String query,
                                  Binding binding, int fetchSize) {
        return messages(client);
    }

    private static Flux<Message> messages(Client client) {
        // the driver prepares a statement again when the server has lost it, and passes no error on
        Flux<Message> exchange = client.exchange().<Message>handle((message, sink) -> {
            if (!(message instanceof ErrorToken) || ((ErrorToken) message).getNumber() != 8179) {
                sink.next(message);
            }
        });
        OnCursorComplete cursorComplete = new OnCursorComplete();
        return takeUntil(Operators.discardOnCancel(exchange), cursorComplete);
    }

    /** As {@code takeUntilOther}: it cancels what is before it, and completes. */
    private static Flux<Message> takeUntil(Flux<Message> source, OnCursorComplete cursorComplete) {
        return new Flux<Message>() {
            @Override
            public void subscribe(CoreSubscriber<? super Message> actual) {
                CURSORS.add(cursorComplete);
                source.subscribe(new CoreSubscriber<Message>() {
                    @Override
                    public void onSubscribe(Subscription s) {
                        cursorComplete.trigger = () -> {
                            s.cancel();
                            actual.onComplete();
                        };
                        actual.onSubscribe(s);
                    }

                    @Override
                    public void onNext(Message message) {
                        actual.onNext(message);
                    }

                    @Override
                    public void onError(Throwable t) {
                        actual.onError(t);
                    }

                    @Override
                    public void onComplete() {
                        actual.onComplete();
                    }
                });
            }
        };
    }

    static class OnCursorComplete implements Runnable {

        private Runnable trigger;

        @Override
        public void run() {
            trigger.run();
        }
    }
}
