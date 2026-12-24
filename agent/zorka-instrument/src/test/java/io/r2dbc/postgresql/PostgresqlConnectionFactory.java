package io.r2dbc.postgresql;

import io.r2dbc.postgresql.codec.BuiltinDynamicCodecs;
import io.r2dbc.spi.Result;
import org.reactivestreams.Publisher;

import java.util.Arrays;
import java.util.List;

/** Fake: what the driver executes on a new connection before the application gets it, through its own SPI methods. */
public final class PostgresqlConnectionFactory {

    public List<Publisher<? extends Result>> prepare(PostgresqlConnection connection) {
        return Arrays.asList(getIsolationLevel(connection), new BuiltinDynamicCodecs().register(connection).execute());
    }

    private Publisher<? extends Result> getIsolationLevel(PostgresqlConnection connection) {
        return connection.createStatement("SHOW TRANSACTION ISOLATION LEVEL").execute();
    }
}
