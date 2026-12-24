package io.r2dbc.postgresql;

import io.r2dbc.postgresql.client.ReactorNettyClient;
import io.r2dbc.postgresql.client.SingleHostConfiguration;
import io.r2dbc.postgresql.message.backend.BackendMessage;
import io.r2dbc.postgresql.util.Operators;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Flux;

/** Fake of the driver's connection. */
public final class PostgresqlConnection implements Connection {
    private final ConnectionResources resources;

    /** @param wrapped true for the publishers of 1.1.x, false for those of 1.0.x */
    public PostgresqlConnection(ReactorNettyClient client, boolean wrapped) {
        this.resources = new ConnectionResources(client, new PostgresqlConnectionConfiguration("shop",
            new SingleHostConfiguration("pg-1", 5432)), wrapped);
    }

    @Override
    public PostgresqlStatement createStatement(String sql) {
        return new PostgresqlStatement(resources, sql);
    }

    @Override
    public PostgresqlBatch createBatch() {
        return new PostgresqlBatch(resources);
    }

    /** {@code BEGIN}: an exchange without a statement. */
    public Flux<BackendMessage> beginTransaction() {
        ExceptionFactory factory = ExceptionFactory.withSql("BEGIN");
        return Operators.discardOnCancel(resources.getClient().exchange())
            .<BackendMessage>handle(factory::handleErrorResponse);
    }
}
