package org.mariadb.r2dbc.client;

import org.mariadb.r2dbc.message.ClientMessage;
import org.mariadb.r2dbc.message.client.ExecutePacket;
import org.mariadb.r2dbc.message.client.PreparePacket;
import org.mariadb.r2dbc.message.ServerMessage;
import reactor.core.publisher.Flux;

/** Fake of both clients. */
public interface Client {
    Flux<ServerMessage> sendCommand(ClientMessage message, DecoderState state, String sql, boolean reexecutable);

    Flux<ServerMessage> sendCommand(PreparePacket prepare, ExecutePacket execute, boolean reexecutable);
}
