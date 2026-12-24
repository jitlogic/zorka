package io.r2dbc.mssql;

import io.r2dbc.mssql.message.Message;
import io.r2dbc.mssql.message.token.ErrorToken;
import io.r2dbc.mssql.message.token.RowToken;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.Result;
import reactor.core.publisher.Flux;

/** Fake of a result: an error of the server becomes an exception when it is read. */
final class MssqlResult implements Result {
    private final Flux<Message> messages;

    MssqlResult(Flux<Message> messages) {
        this.messages = messages;
    }

    @Override
    public Flux<Object> map() {
        return messages.<Object>handle((m, sink) -> {
            if (m instanceof ErrorToken) {
                sink.error(new R2dbcException(Long.toString(((ErrorToken) m).getNumber())));
            } else if (m instanceof RowToken) {
                sink.next(m);
            }
        });
    }

    @Override
    public Flux<Object> flatMap() {
        return map();
    }
}
