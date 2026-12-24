package io.asyncer.r2dbc.mysql;

import io.asyncer.r2dbc.mysql.client.FluxExchangeable;
import io.asyncer.r2dbc.mysql.message.server.ServerMessage;
import reactor.core.publisher.SynchronousSink;

/** Fake of the exchange of a server-prepared statement. */
final class PrepareExchangeable extends FluxExchangeable<ServerMessage> {
    private final String sql;

    PrepareExchangeable(String sql) {
        this.sql = sql;
    }

    @Override
    public void accept(ServerMessage message, SynchronousSink<ServerMessage> sink) {
        sink.next(message);
    }

    @Override
    public void dispose() {
    }
}
