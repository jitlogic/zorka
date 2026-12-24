package org.mariadb.r2dbc;

import com.example.r2dbcapp.R2dbcScenarios;
import io.r2dbc.spi.Statement;
import org.mariadb.r2dbc.client.Client;
import org.mariadb.r2dbc.client.DecoderState;
import org.mariadb.r2dbc.message.client.ExecutePacket;
import org.mariadb.r2dbc.message.client.PreparePacket;
import org.mariadb.r2dbc.message.client.QueryPacket;
import org.mariadb.r2dbc.message.client.QueryWithParametersPacket;
import org.mariadb.r2dbc.message.server.ErrorPacket;
import org.mariadb.r2dbc.message.ServerMessage;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Fake of the statements: without parameters, with them, and prepared on the server before. */
final class MariadbStatement implements Statement {
    private final Client client;
    private final String sql;
    private final boolean prepare;
    private int bindings;

    MariadbStatement(Client client, String sql, boolean prepare) {
        this.client = client;
        this.sql = sql;
        this.prepare = prepare;
    }

    @Override
    public Statement add() {
        return this;
    }

    @Override
    public Statement bind(int index, Object value) {
        bindings++;
        return this;
    }

    @Override
    public Statement returnGeneratedValues(String... columns) {
        return this;
    }

    @Override
    public Flux<MariadbResult> execute() {
        List<Supplier<Flux<ServerMessage>>> requests = new ArrayList<Supplier<Flux<ServerMessage>>>();
        if (prepare) {
            requests.add(this::prepared);
        } else if (bindings == 0) {
            requests.add(() -> client.sendCommand(new QueryPacket(sql), DecoderState.QUERY_RESPONSE, sql, false));
        }
        for (int i = 0; !prepare && i < bindings; i++) {
            requests.add(() -> client.sendCommand(new QueryWithParametersPacket(sql), DecoderState.QUERY_RESPONSE,
                null, false));
        }
        return R2dbcScenarios.made(new Results(requests));
    }

    /** The preparation is an exchange of its own; the execution follows on the thread that gets the answer. */
    private Flux<ServerMessage> prepared() {
        return new Flux<ServerMessage>() {
            @Override
            public void subscribe(CoreSubscriber<? super ServerMessage> actual) {
                client.sendCommand(new PreparePacket(sql), DecoderState.PREPARE_RESPONSE, sql, true)
                    .subscribe(new CoreSubscriber<ServerMessage>() {
                        @Override
                        public void onSubscribe(Subscription s) {
                        }

                        @Override
                        public void onNext(ServerMessage message) {
                            if (message instanceof ErrorPacket) {
                                actual.onNext(message);
                            } else {
                                client.sendCommand(new ExecutePacket(sql), DecoderState.QUERY_RESPONSE, null, false)
                                    .subscribe(actual);
                            }
                        }

                        @Override
                        public void onError(Throwable t) {
                            actual.onError(t);
                        }

                        @Override
                        public void onComplete() {
                        }
                    });
            }
        };
    }
}
