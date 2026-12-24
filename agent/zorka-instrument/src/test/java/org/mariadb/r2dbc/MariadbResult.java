package org.mariadb.r2dbc;

import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Result;
import org.mariadb.r2dbc.message.server.ErrorPacket;
import org.mariadb.r2dbc.message.server.RowPacket;
import org.mariadb.r2dbc.message.ServerMessage;
import reactor.core.publisher.Flux;

/** Fake of a result: an error of the server becomes an exception when it is read. */
final class MariadbResult implements Result {
    private final Flux<ServerMessage> messages;

    MariadbResult(Flux<ServerMessage> messages) {
        this.messages = messages;
    }

    @Override
    public Flux<Object> map() {
        return messages.<Object>handle((m, sink) -> {
            if (m instanceof ErrorPacket) {
                sink.error(new R2dbcException(((ErrorPacket) m).sqlState()));
            } else if (m instanceof RowPacket) {
                sink.next(m);
            }
        });
    }

    @Override
    public Flux<Object> flatMap() {
        return map();
    }
}
