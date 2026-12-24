package org.mariadb.r2dbc;

import io.r2dbc.spi.Batch;
import org.mariadb.r2dbc.client.Client;
import org.mariadb.r2dbc.client.DecoderState;
import org.mariadb.r2dbc.message.client.QueryPacket;
import org.mariadb.r2dbc.message.ServerMessage;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/** Fake of the batch: joined with multi-queries, which calls {@code sendCommand} at once, else one by one. */
final class MariadbBatch implements Batch {
    private final Client client;
    private final boolean multiQueries;
    private final List<String> statements = new ArrayList<String>();

    MariadbBatch(Client client, boolean multiQueries) {
        this.client = client;
        this.multiQueries = multiQueries;
    }

    @Override
    public Batch add(String sql) {
        statements.add(sql);
        return this;
    }

    @Override
    public Flux<MariadbResult> execute() {
        if (multiQueries) {
            Flux<ServerMessage> messages = client.sendCommand(new QueryPacket(String.join(";", statements)),
                DecoderState.QUERY_RESPONSE, null, true);
            return new Results(Collections.<Supplier<Flux<ServerMessage>>>singletonList(() -> messages));
        }
        List<Supplier<Flux<ServerMessage>>> requests = new ArrayList<Supplier<Flux<ServerMessage>>>();
        for (String sql : statements) {
            requests.add(() -> client.sendCommand(new QueryPacket(sql), DecoderState.QUERY_RESPONSE, null, false));
        }
        return new Results(requests);
    }
}
