package io.r2dbc.postgresql.client;

import io.r2dbc.postgresql.message.backend.BackendMessage;
import io.r2dbc.postgresql.message.backend.ReadyForQuery;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.function.Predicate;

/** Fake with the {@code Conversation} of 1.0.2 to 1.1.3, private and with a private constructor; the test is the server. */
public final class ReactorNettyClient {

    private static class Conversation {
        private final Predicate<BackendMessage> takeUntil;
        private final FluxSink<BackendMessage> sink;

        private Conversation(Predicate<BackendMessage> takeUntil, FluxSink<BackendMessage> sink) {
            this.takeUntil = takeUntil;
            this.sink = sink;
        }

        public boolean canComplete(BackendMessage item) {
            return takeUntil.test(item);
        }

        public void complete(BackendMessage item) {
            if (!sink.isCancelled()) {
                sink.complete();
            }
        }

        public void emit(BackendMessage item) {
            sink.next(item);
        }

        public void onError(Throwable throwable) {
            if (!sink.isCancelled()) {
                sink.error(throwable);
            }
        }
    }

    private final Queue<Conversation> conversations = new ArrayDeque<Conversation>();

    public Flux<BackendMessage> exchange() {
        return Flux.create(sink -> conversations.add(new Conversation(ReadyForQuery.class::isInstance, sink)));
    }

    /** The server sends a message. */
    public void receive(BackendMessage message) {
        Conversation c = conversations.peek();
        if (c.canComplete(message)) {
            conversations.poll();
            c.complete(message);
        } else {
            c.emit(message);
        }
    }

    /** The connection is lost. */
    public void drainError(Throwable e) {
        Conversation c;
        while ((c = conversations.poll()) != null) {
            c.onError(e);
        }
    }

    public int open() {
        return conversations.size();
    }
}
