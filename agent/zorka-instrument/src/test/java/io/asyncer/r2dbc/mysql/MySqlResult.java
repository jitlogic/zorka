package io.asyncer.r2dbc.mysql;

import io.asyncer.r2dbc.mysql.message.server.ErrorMessage;
import io.asyncer.r2dbc.mysql.message.server.RowMessage;
import io.asyncer.r2dbc.mysql.message.server.ServerMessage;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Result;
import reactor.core.publisher.Flux;

/** Fake of a result: an error of the server becomes an exception when it is read. */
final class MySqlResult implements Result {
    private final Flux<ServerMessage> messages;

    MySqlResult(Flux<ServerMessage> messages) {
        this.messages = messages;
    }

    @Override
    public Flux<Object> map() {
        return messages.<Object>handle((m, sink) -> {
            if (m instanceof ErrorMessage) {
                sink.error(new R2dbcException(((ErrorMessage) m).getSqlState()));
            } else if (m instanceof RowMessage) {
                sink.next(m);
            }
        });
    }

    @Override
    public Flux<Object> flatMap() {
        return map();
    }
}
