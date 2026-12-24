package org.mariadb.r2dbc.client;

import org.mariadb.r2dbc.message.ClientMessage;
import org.mariadb.r2dbc.message.client.ExecutePacket;
import org.mariadb.r2dbc.message.client.PreparePacket;
import org.mariadb.r2dbc.message.ServerMessage;
import org.mariadb.r2dbc.util.HostAddress;
import reactor.core.publisher.Flux;

import java.util.ArrayDeque;
import java.util.Queue;

/** Fake of the client of one connection; the test is the server. */
public final class SimpleClient implements Client {

    protected final HostAddress hostAddress = new HostAddress("maria-1", 3306);
    private final Queue<Exchange> exchanges = new ArrayDeque<Exchange>();

    @Override
    public Flux<ServerMessage> sendCommand(ClientMessage message, DecoderState state, String sql,
                                           boolean reexecutable) {
        return Flux.create(sink -> exchanges.add(new Exchange(sink, state, sql)));
    }

    @Override
    public Flux<ServerMessage> sendCommand(PreparePacket prepare, ExecutePacket execute, boolean reexecutable) {
        return Flux.create(sink -> exchanges.add(new Exchange(sink, DecoderState.QUERY_RESPONSE, "pipelined")));
    }

    /** As 1.1.4 sends {@code BEGIN} and {@code COMMIT}: an exchange without {@code sendCommand}. */
    public Flux<ServerMessage> direct(String sql) {
        return Flux.create(sink -> exchanges.add(new Exchange(sink, DecoderState.QUERY_RESPONSE, sql)));
    }

    /** As the driver waits for the handshake of a new connection: an exchange without SQL. */
    public Flux<ServerMessage> receive(DecoderState state) {
        return Flux.create(sink -> exchanges.add(new Exchange(sink, state, null)));
    }

    public void receive(ServerMessage message) {
        if (exchanges.peek().emit(message)) {
            exchanges.poll();
        }
    }

    public void lose(Throwable e) {
        Exchange exchange;
        while ((exchange = exchanges.poll()) != null) {
            exchange.onError(e);
        }
    }
}
