package io.r2dbc.postgresql;

import io.r2dbc.postgresql.client.SingleHostConfiguration;

/** Fake with the package-private getters of the driver. */
public final class PostgresqlConnectionConfiguration {
    private final String database;
    private final SingleHostConfiguration singleHostConfiguration;

    public PostgresqlConnectionConfiguration(String database, SingleHostConfiguration host) {
        this.database = database;
        this.singleHostConfiguration = host;
    }

    String getDatabase() {
        return database;
    }

    SingleHostConfiguration getSingleHostConfiguration() {
        return singleHostConfiguration;
    }
}
