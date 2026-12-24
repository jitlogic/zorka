package io.r2dbc.mssql.client;

import io.r2dbc.mssql.message.Message;
import io.r2dbc.mssql.message.token.DoneToken;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.ArrayDeque;
import java.util.Queue;

/** Fake of the client of one connection; the test is the server. */
public final class Client {

    private final Queue<FluxSink<Message>> conversations = new ArrayDeque<FluxSink<Message>>();

    public Flux<Message> exchange() {
        return Flux.create(conversations::add);
    }

    public void receive(Message message) {
        FluxSink<Message> sink = conversations.peek();
        sink.next(message);
        if (message instanceof DoneToken) {
            conversations.poll();
            sink.complete();
        }
    }

    public void lose(Throwable e) {
        FluxSink<Message> sink;
        while ((sink = conversations.poll()) != null) {
            sink.error(e);
        }
    }
}
