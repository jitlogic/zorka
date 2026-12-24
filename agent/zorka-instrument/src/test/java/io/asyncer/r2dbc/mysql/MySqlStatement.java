package io.asyncer.r2dbc.mysql;

import com.example.r2dbcapp.R2dbcScenarios;
import io.asyncer.r2dbc.mysql.client.FluxExchangeable;
import io.asyncer.r2dbc.mysql.client.ReactorNettyClient;
import io.asyncer.r2dbc.mysql.message.server.ServerMessage;
import io.r2dbc.spi.Statement;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Fake of the statements: without parameters, with them, and server-prepared. */
final class MySqlStatement implements Statement {

    /** As {@code ParameterizedStatementSupport$Bindings}. */
    private static final class Bindings {
        private final List<Object> bindings = new ArrayList<Object>();
        private boolean current;
    }

    private final ReactorNettyClient client;
    private final String sql;
    private final boolean prepare;
    /** True for 1.0.6, which sends a statement without parameters through a handler. */
    private final boolean handler;
    private final Bindings bindings;

    MySqlStatement(ReactorNettyClient client, String sql, boolean prepare, boolean handler) {
        this.client = client;
        this.sql = sql;
        this.prepare = prepare;
        this.handler = handler;
        this.bindings = sql.contains("?") ? new Bindings() : null;
    }

    @Override
    public Statement add() {
        bindings.current = false;
        return this;
    }

    @Override
    public Statement bind(int index, Object value) {
        if (!bindings.current) {
            bindings.bindings.add(value);
            bindings.current = true;
        }
        return this;
    }

    @Override
    public Statement returnGeneratedValues(String... columns) {
        return this;
    }

    @Override
    public Flux<MySqlResult> execute() {
        if (bindings == null && !prepare && handler) {
            return results(() -> client.exchange(sql));
        }
        return results(() -> client.exchange(exchangeable()));
    }

    private FluxExchangeable<ServerMessage> exchangeable() {
        if (prepare) {
            return new PrepareExchangeable(sql.replaceAll("\\?\\w+", "?"));
        }
        return bindings != null ? new TextQueryExchangeable(new Query(sql)) : new SimpleQueryExchangeable(sql);
    }

    /** As {@code windowUntil}: the exchange is made when the result is subscribed to. */
    static Flux<MySqlResult> results(Supplier<Flux<ServerMessage>> exchange) {
        return R2dbcScenarios.made(new Flux<MySqlResult>() {
            @Override
            public void subscribe(CoreSubscriber<? super MySqlResult> actual) {
                actual.onSubscribe(new Subscription() {
                    @Override
                    public void request(long n) {
                    }

                    @Override
                    public void cancel() {
                    }
                });
                actual.onNext(R2dbcScenarios.made(new MySqlResult(exchange.get())));
                actual.onComplete();
            }
        });
    }
}
