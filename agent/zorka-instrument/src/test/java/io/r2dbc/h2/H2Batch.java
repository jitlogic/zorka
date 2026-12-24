package io.r2dbc.h2;

import io.r2dbc.h2.client.SessionClient;
import io.r2dbc.spi.Batch;
import io.r2dbc.spi.Result;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;

/** Fake of the driver's batch. */
public final class H2Batch implements Batch {
    private final SessionClient client;
    private final List<String> statements = new ArrayList<String>();

    H2Batch(SessionClient client) {
        this.client = client;
    }

    @Override
    public H2Batch add(String sql) {
        statements.add(sql);
        return this;
    }

    @Override
    public Flux<Result> execute() {
        return new H2Statement(client, "").run(statements.toArray(new String[0]));
    }
}
