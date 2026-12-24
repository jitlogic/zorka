package org.springframework.r2dbc.core;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Result;
import reactor.core.publisher.Flux;

import java.util.function.Function;

/** Fake of {@code DatabaseClient}: what {@code sql(..).fetch()} makes, to be applied when a connection is there. */
public final class DatabaseClient {

    private DatabaseClient() {
    }

    public static Function<Connection, Flux<Result>> fetch(String sql) {
        return new ResultFunction(() -> sql, (c, s) ->
            s.contains("$1") ? c.createStatement(s).bind(0, 7) : c.createStatement(s));
    }
}
