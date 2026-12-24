package io.r2dbc.postgresql;

import io.r2dbc.postgresql.message.backend.BackendMessage;
import io.r2dbc.postgresql.message.backend.ErrorResponse;
import io.r2dbc.postgresql.util.Operators;
import reactor.core.publisher.Flux;

/** Fake of the extended query flow: every message passes the factory. */
class ExtendedFlowDelegate {

    public static Flux<BackendMessage> runQuery(ConnectionResources resources, ExceptionFactory factory, String query,
                                                Object binding) {
        Flux<BackendMessage> exchange = Operators.discardOnCancel(
            resources.getClient().exchange().<BackendMessage>handle((message, sink) -> {
                if (!(message instanceof ErrorResponse && ((ErrorResponse) message).isReprepare())) {
                    sink.next(message);
                }
            }));
        return exchange.handle(factory::handleErrorResponse);
    }
}
