package io.r2dbc.mssql;

import io.r2dbc.mssql.codec.Codecs;

/** Fake of the configuration, with the {@code toConnectionOptions} of 1.0.2 and of 1.0.4 on. */
final class MssqlConnectionConfiguration {
    private final String host = "mssql-1";
    private final int port = 1433;
    private final String database = "shop";

    ConnectionOptions toConnectionOptions() {
        return new ConnectionOptions();
    }

    ConnectionOptions toConnectionOptions(Codecs codecs) {
        return new ConnectionOptions();
    }
}
