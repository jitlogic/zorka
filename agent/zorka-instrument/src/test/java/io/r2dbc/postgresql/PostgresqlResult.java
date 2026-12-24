package io.r2dbc.postgresql;

import io.r2dbc.postgresql.api.ErrorDetails;
import io.r2dbc.postgresql.message.backend.BackendMessage;
import io.r2dbc.postgresql.message.backend.ErrorResponse;
import io.r2dbc.spi.Result;
import reactor.core.publisher.Flux;

/** Fake of the driver's result. */
final class PostgresqlResult implements Result {
    private final Flux<BackendMessage> messages;
    private final ExceptionFactory factory;

    PostgresqlResult(Flux<BackendMessage> messages, ExceptionFactory factory) {
        this.messages = messages;
        this.factory = factory;
    }

    @Override
    public Flux<Object> map() {
        return messages.<Object>handle((message, sink) -> {
            if (message instanceof ErrorResponse) {
                factory.handleErrorResponse(message, new reactor.core.publisher.SynchronousSink<BackendMessage>() {
                    @Override
                    public void next(BackendMessage m) {
                        sink.next(m);
                    }

                    @Override
                    public void error(Throwable e) {
                        sink.error(e);
                    }
                });
            } else {
                sink.next("row");
            }
        });
    }

    @Override
    public Flux<Object> flatMap() {
        return messages.<Object>handle((message, sink) -> {
            if (message instanceof ErrorResponse) {
                sink.error(factory.createException(new ErrorDetails((ErrorResponse) message)));
            } else {
                sink.next("row");
            }
        });
    }
}
