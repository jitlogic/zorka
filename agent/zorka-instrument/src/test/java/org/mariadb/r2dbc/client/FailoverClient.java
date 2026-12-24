package org.mariadb.r2dbc.client;

import org.mariadb.r2dbc.message.ClientMessage;
import org.mariadb.r2dbc.message.client.ExecutePacket;
import org.mariadb.r2dbc.message.client.PreparePacket;
import org.mariadb.r2dbc.message.ServerMessage;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicReference;

/** Fake of the client that reconnects: it holds the one of the connection. */
public final class FailoverClient implements Client {

    private final AtomicReference<Client> client;

    public FailoverClient(Client client) {
        this.client = new AtomicReference<Client>(client);
    }

    @Override
    public Flux<ServerMessage> sendCommand(ClientMessage message, DecoderState state, String sql,
                                           boolean reexecutable) {
        return client.get().sendCommand(message, state, sql, reexecutable);
    }

    @Override
    public Flux<ServerMessage> sendCommand(PreparePacket prepare, ExecutePacket execute, boolean reexecutable) {
        return client.get().sendCommand(prepare, execute, reexecutable);
    }
}
