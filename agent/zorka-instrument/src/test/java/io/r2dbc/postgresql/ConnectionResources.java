package io.r2dbc.postgresql;

import io.r2dbc.postgresql.client.ReactorNettyClient;

/** Fake of the driver's resources of a connection. */
final class ConnectionResources {
    private final ReactorNettyClient client;
    private final PostgresqlConnectionConfiguration configuration;
    /** True for 1.1.x, where {@code execute()} returns a wrapper of the driver's Flux. */
    final boolean wrapped;

    ConnectionResources(ReactorNettyClient client, PostgresqlConnectionConfiguration configuration, boolean wrapped) {
        this.client = client;
        this.configuration = configuration;
        this.wrapped = wrapped;
    }

    ReactorNettyClient getClient() {
        return client;
    }

    PostgresqlConnectionConfiguration getConfiguration() {
        return configuration;
    }
}
