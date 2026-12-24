package io.asyncer.r2dbc.mysql;

import io.asyncer.r2dbc.mysql.client.ReactorNettyClient;
import io.r2dbc.spi.Batch;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

/** Fake of the batch joined into one request, and of the one sent statement by statement. */
final class MySqlBatch implements Batch {
    private final ReactorNettyClient client;
    private final boolean synthetic;
    private final List<String> statements = new ArrayList<String>();

    MySqlBatch(ReactorNettyClient client, boolean synthetic) {
        this.client = client;
        this.synthetic = synthetic;
    }

    @Override
    public Batch add(String sql) {
        statements.add(sql);
        return this;
    }

    @Override
    public Flux<MySqlResult> execute() {
        return MySqlStatement.results(() -> client.exchange(synthetic
            ? new MultiQueryExchangeable(statements.iterator())
            : new SimpleQueryExchangeable(String.join(";", statements))));
    }
}
