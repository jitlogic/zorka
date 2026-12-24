package io.r2dbc.postgresql;

import io.r2dbc.postgresql.message.backend.BackendMessage;
import io.r2dbc.postgresql.util.Operators;
import io.r2dbc.spi.Statement;
import org.reactivestreams.Subscription;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;

import java.util.ArrayDeque;

/** Fake of the driver's statement, with its covariant return types (and so compiler bridges). */
final class PostgresqlStatement implements Statement {
    private final ConnectionResources resources;
    private final String sql;
    private final boolean parameters;
    private final ArrayDeque<Object[]> bindings = new ArrayDeque<Object[]>();
    private String[] generatedColumns;

    PostgresqlStatement(ConnectionResources resources, String sql) {
        this.resources = resources;
        this.sql = sql;
        this.parameters = sql.contains("$1");
    }

    @Override
    public PostgresqlStatement add() {
        bindings.add(new Object[1]);
        return this;
    }

    @Override
    public PostgresqlStatement bind(int index, Object value) {
        if (bindings.isEmpty()) {
            bindings.add(new Object[1]);
        }
        bindings.peekLast()[0] = value;
        return this;
    }

    @Override
    public PostgresqlStatement returnGeneratedValues(String... columns) {
        this.generatedColumns = columns;
        return this;
    }

    @Override
    public Flux<PostgresqlResult> execute() {
        return execute(generatedColumns == null ? sql : sql + " RETURNING " + String.join(", ", generatedColumns));
    }

    private Flux<PostgresqlResult> execute(String sql) {
        ExceptionFactory factory = ExceptionFactory.withSql(sql);
        if (parameters) {
            if (bindings.isEmpty()) {
                throw new IllegalStateException("No parameters have been bound");
            }
            return Flux.create(sink -> next(factory, sql, sink, bindings.size()));
        }
        Flux<PostgresqlResult> window = window(Operators.discardOnCancel(resources.getClient().exchange()), factory);
        Flux<PostgresqlResult> ret = Operators.discardOnCancel(window, () -> { });
        return resources.wrapped ? ret.wrapped() : ret;
    }

    /** One result per binding; the exchange of each starts when it is consumed, that of the next when it completes. */
    private void next(ExceptionFactory factory, String sql, FluxSink<PostgresqlResult> sink, int left) {
        Flux<BackendMessage> messages =
            Flux.defer(() -> ExtendedFlowDelegate.runQuery(resources, factory, sql, "binding"));
        sink.next(new PostgresqlResult(onComplete(messages, () -> {
            if (left > 1) {
                next(factory, sql, sink, left - 1);
            } else {
                sink.complete();
            }
        }), factory));
    }

    private static Flux<BackendMessage> onComplete(Flux<BackendMessage> source, Runnable then) {
        return new Flux<BackendMessage>() {
            @Override
            public void subscribe(CoreSubscriber<? super BackendMessage> actual) {
                source.subscribe(new CoreSubscriber<BackendMessage>() {
                    @Override
                    public void onSubscribe(Subscription s) {
                        actual.onSubscribe(s);
                    }

                    @Override
                    public void onNext(BackendMessage m) {
                        actual.onNext(m);
                    }

                    @Override
                    public void onError(Throwable t) {
                        actual.onError(t);
                    }

                    @Override
                    public void onComplete() {
                        then.run();
                        actual.onComplete();
                    }
                });
            }
        };
    }

    /** As {@code windowUntil}: a result with the messages from the first on, which arrive while it is consumed. */
    private static Flux<PostgresqlResult> window(Flux<BackendMessage> source, ExceptionFactory factory) {
        return new Flux<PostgresqlResult>() {
            @Override
            public void subscribe(CoreSubscriber<? super PostgresqlResult> actual) {
                source.subscribe(new CoreSubscriber<BackendMessage>() {
                    private FluxSink<BackendMessage> window;

                    @Override
                    public void onSubscribe(Subscription s) {
                        actual.onSubscribe(s);
                    }

                    @Override
                    public void onNext(BackendMessage m) {
                        if (window == null) {
                            actual.onNext(new PostgresqlResult(Flux.create(sink -> window = sink), factory));
                        }
                        window.next(m);
                    }

                    @Override
                    public void onError(Throwable t) {
                        actual.onError(t);
                    }

                    @Override
                    public void onComplete() {
                        if (window != null) {
                            window.complete();
                        }
                        actual.onComplete();
                    }
                });
            }
        };
    }
}
