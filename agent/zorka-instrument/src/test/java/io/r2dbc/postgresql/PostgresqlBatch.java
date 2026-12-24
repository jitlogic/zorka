package io.r2dbc.postgresql;

import io.r2dbc.spi.Batch;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

/** Fake of the driver's batch: one statement of the joined SQL. */
final class PostgresqlBatch implements Batch {
    private final ConnectionResources resources;
    private final List<String> statements = new ArrayList<String>();

    PostgresqlBatch(ConnectionResources resources) {
        this.resources = resources;
    }

    @Override
    public PostgresqlBatch add(String sql) {
        statements.add(sql);
        return this;
    }

    @Override
    public Flux<PostgresqlResult> execute() {
        return new PostgresqlStatement(resources, String.join("; ", statements)).execute();
    }
}
