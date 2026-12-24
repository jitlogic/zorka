package io.r2dbc.postgresql.codec;

import io.r2dbc.postgresql.PostgresqlConnection;
import io.r2dbc.spi.Statement;

/** Fake of the driver's look-up of extension types, which it runs on every new connection. */
public class BuiltinDynamicCodecs {

    public Statement register(PostgresqlConnection connection) {
        return createQuery(connection);
    }

    private Statement createQuery(PostgresqlConnection connection) {
        return connection.createStatement("SELECT oid, * FROM pg_catalog.pg_type WHERE typname IN ('hstore')");
    }
}
