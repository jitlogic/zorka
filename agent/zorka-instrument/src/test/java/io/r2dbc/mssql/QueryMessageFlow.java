package io.r2dbc.mssql;

import io.r2dbc.mssql.client.Client;
import io.r2dbc.mssql.message.Message;
import io.r2dbc.mssql.util.Operators;
import reactor.core.publisher.Flux;

/** Fake of the flow of a SQL batch. */
final class QueryMessageFlow {

    static Flux<Message> exchange(Client client, String query) {
        return Operators.discardOnCancel(client.exchange());
    }
}
