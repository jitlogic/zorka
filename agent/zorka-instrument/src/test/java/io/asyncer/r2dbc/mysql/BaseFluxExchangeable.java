package io.asyncer.r2dbc.mysql;

import io.asyncer.r2dbc.mysql.client.FluxExchangeable;
import io.asyncer.r2dbc.mysql.message.server.ServerMessage;
import reactor.core.publisher.SynchronousSink;

/** Fake of the common handler of the responses. */
abstract class BaseFluxExchangeable extends FluxExchangeable<ServerMessage> {
    @Override
    public final void accept(ServerMessage message, SynchronousSink<ServerMessage> sink) {
        sink.next(message);
    }

    @Override
    public void dispose() {
    }
}
