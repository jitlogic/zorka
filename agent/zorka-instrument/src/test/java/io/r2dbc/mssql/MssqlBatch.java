package io.r2dbc.mssql;

import io.r2dbc.mssql.client.Client;
import io.r2dbc.spi.Batch;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

/** Fake: a batch is one statement of the joined SQL. */
final class MssqlBatch implements Batch {
    private final Client client;
    private final List<String> statements = new ArrayList<String>();

    MssqlBatch(Client client) {
        this.client = client;
    }

    @Override
    public Batch add(String sql) {
        statements.add(sql);
        return this;
    }

    @Override
    public Flux<MssqlResult> execute() {
        return new MssqlStatement(client, String.join("; ", statements), "").execute();
    }
}
