package io.r2dbc.postgresql;

import io.r2dbc.postgresql.api.ErrorDetails;
import io.r2dbc.postgresql.message.backend.BackendMessage;
import io.r2dbc.postgresql.message.backend.ErrorResponse;
import io.r2dbc.spi.R2dbcBadGrammarException;
import io.r2dbc.spi.R2dbcException;
import reactor.core.publisher.SynchronousSink;

/** Fake with the members of 1.0.2 to 1.1.3. */
final class ExceptionFactory {

    private final String sql;

    private ExceptionFactory(String sql) {
        this.sql = sql;
    }

    static ExceptionFactory withSql(String sql) {
        return new ExceptionFactory(sql);
    }

    private static R2dbcException createException(ErrorDetails details, String sql) {
        return new R2dbcBadGrammarException("[" + details.getCode() + "] " + sql);
    }

    public R2dbcException createException(ErrorDetails details) {
        return createException(details, this.sql);
    }

    void handleErrorResponse(BackendMessage message, SynchronousSink<BackendMessage> sink) {
        if (message instanceof ErrorResponse) {
            sink.error(createException(new ErrorDetails((ErrorResponse) message), this.sql));
        } else {
            sink.next(message);
        }
    }
}
