package com.example.r2dbcapp;

import io.asyncer.r2dbc.mysql.MySqlConnection;
import io.asyncer.r2dbc.mysql.MySqlSimpleConnection;
import io.r2dbc.h2.H2Connection;
import io.r2dbc.mssql.MssqlConnection;
import io.r2dbc.pool.ConnectionPool;
import io.r2dbc.pool.ConnectionPoolConfiguration;
import io.r2dbc.pool.PooledConnection;
import io.r2dbc.postgresql.PostgresqlConnection;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import io.r2dbc.postgresql.client.ReactorNettyClient;
import io.r2dbc.postgresql.message.backend.DataRow;
import io.r2dbc.postgresql.message.backend.ErrorResponse;
import io.r2dbc.postgresql.message.backend.ReadyForQuery;
import io.r2dbc.spi.Batch;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Result;
import io.r2dbc.spi.Statement;
import oracle.r2dbc.impl.OracleConnectionImpl;
import org.mariadb.r2dbc.MariadbConnection;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscription;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.relational.core.query.Query;
import org.springframework.data.relational.core.query.Update;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * An application on the R2DBC fakes, driven step by step through a session object; the tests reach it through
 * {@code TransformingLoader.call} with JDK types only.
 */
public final class R2dbcScenarios {

    private R2dbcScenarios() {
    }

    public static final class Item {
    }

    /** What the driver of the session opened last has made: statement, publisher, result. */
    private static final List<Object> MADE = Collections.synchronizedList(new ArrayList<Object>());

    /** The fakes pass here what they give to the application. */
    public static <T> T made(T obj) {
        MADE.add(obj);
        return obj;
    }

    /** A fake connection whose server the test plays. */
    public interface Server {
        /** @return false for a step of the application */
        boolean server(String step);
    }

    /** One connection, the statement made last and what its subscriber saw. */
    private static final class Session {
        private final ReactorNettyClient client = new ReactorNettyClient();
        private final Connection driver;
        private final Connection connection;
        private Statement statement;
        private Batch batch;
        private Function<Connection, Flux<Result>> function;
        private Supplier<Function<Connection, Flux<Result>>> deferred;
        private Publisher<? extends Result> publisher;
        private Object result;
        private Subscription subscription;
        private Subscription rows;
        private final StringBuilder seen = new StringBuilder();

        Session(String kind) {
            driver = driver(kind, client);
            connection = new PooledConnection(driver);
        }

        private static Connection driver(String kind, ReactorNettyClient client) {
            switch (kind) {
                case "h2":
                    return new H2Connection();
                case "mysql-1.0":
                    return new MySqlConnection(false);
                case "mysql-1.0-prepare":
                    return new MySqlConnection(true);
                case "mysql-1.4":
                    return new MySqlSimpleConnection(false);
                case "mysql-1.4-prepare":
                    return new MySqlSimpleConnection(true);
                case "mariadb":
                    return new MariadbConnection("");
                case "mariadb-failover":
                    return new MariadbConnection("failover");
                case "mariadb-multi":
                    return new MariadbConnection("multi");
                case "mariadb-prepare":
                    return new MariadbConnection("prepare");
                case "mssql":
                    return new MssqlConnection(true, "");
                case "mssql-1.0.7":
                    return new MssqlConnection(false, "");
                case "mssql-cursor":
                    return new MssqlConnection(false, "cursor");
                case "mssql-prepared":
                    return new MssqlConnection(true, "prepared");
                case "oracle":
                    return new OracleConnectionImpl("");
                case "oracle-call":
                    return new OracleConnectionImpl("call");
                default:
                    return new PostgresqlConnection(client, kind.equals("pg-1.1"));
            }
        }

        private void saw(String what) {
            seen.append(seen.length() > 0 ? " " : "").append(what);
        }

        /** Subscribes as {@code flatMap(Result::map)} does: an error of a result cancels the statement. */
        private void subscribe(boolean segments) {
            subscribe((Flux<?>) publisher, new Signals() {
                @Override
                public void onSubscribe(Subscription s) {
                    subscription = s;
                }

                @Override
                public void onNext(Object result) {
                    saw("result");
                    Session.this.result = result;
                    Result r = (Result) result;
                    subscribe((Flux<?>) (segments ? r.flatMap() : r.map()), new Signals() {
                        @Override
                        public void onSubscribe(Subscription s) {
                            rows = s;
                        }

                        @Override
                        public void onNext(Object row) {
                            saw("row");
                        }

                        @Override
                        public void onError(Throwable t) {
                            saw(t.toString());
                            subscription.cancel();
                        }

                        @Override
                        public void onComplete() {
                        }
                    });
                }

                @Override
                public void onError(Throwable t) {
                    saw(t.toString());
                }

                @Override
                public void onComplete() {
                    saw("complete");
                }
            });
        }

        @SuppressWarnings("unchecked")
        private static void subscribe(Flux<?> flux, Signals subscriber) {
            ((Flux<Object>) flux).subscribe(subscriber);
        }

        private void step(String step) {
            if (driver instanceof Server && ((Server) driver).server(step)) {
                return;
            }
            int colon = step.indexOf(':');
            String arg = colon < 0 ? null : step.substring(colon + 1);
            switch (colon < 0 ? step : step.substring(0, colon)) {
                case "sql":
                    batch = null;
                    statement = connection.createStatement(arg);
                    break;
                case "batch":
                    statement = null;
                    batch = connection.createBatch();
                    for (String s : arg.split("[|]")) {
                        batch.add(s);
                    }
                    break;
                case "bind":
                    statement.bind(0, arg);
                    break;
                case "add":
                    statement.add();
                    break;
                case "generated":
                    statement.returnGeneratedValues(arg);
                    break;
                case "execute":
                    publisher = batch != null ? batch.execute() : statement.execute();
                    break;
                case "execute-other": // its publisher is not subscribed to yet
                    connection.createStatement(arg).execute();
                    break;
                case "subscribe":
                    subscribe(false);
                    break;
                case "subscribe-segments":
                    subscribe(true);
                    break;
                case "row":
                    client.receive(new DataRow());
                    break;
                case "ready":
                    client.receive(new ReadyForQuery());
                    break;
                case "error":
                    client.receive(new ErrorResponse(arg.isEmpty() ? null : arg, false));
                    break;
                case "reprepare":
                    client.receive(new ErrorResponse("26000", true));
                    break;
                case "lost":
                    client.drainError(new java.io.UncheckedIOException(new java.io.IOException("reset")));
                    break;
                case "cancel":
                    rows.cancel();
                    subscription.cancel();
                    break;
                case "connect":
                    for (Publisher<? extends Result> p
                        : new PostgresqlConnectionFactory().prepare((PostgresqlConnection) driver)) {
                        subscribe((Flux<?>) p, new Signals() { });
                        client.receive(new ReadyForQuery());
                    }
                    break;
                case "begin":
                    publisher = null;
                    subscribe(((PostgresqlConnection) driver).beginTransaction(), new Signals() { });
                    break;
                case "commit":
                    ((H2Connection) driver).commitTransaction();
                    break;
                case "validate":
                    ((H2Connection) driver).validate();
                    break;
                case "fetch":
                    function = DatabaseClient.fetch(arg);
                    break;
                case "select":
                    function = new R2dbcEntityTemplate().select(new Query(), Item.class);
                    break;
                case "select-fails":
                    try {
                        new R2dbcEntityTemplate().select(null, Item.class);
                    } catch (IllegalArgumentException e) {
                        saw("refused");
                    }
                    break;
                case "update":
                    function = new R2dbcEntityTemplate().update(new Query(), new Update(), Item.class);
                    break;
                case "delete":
                    function = new R2dbcEntityTemplate().delete(new Item());
                    break;
                case "insert":
                    deferred = new R2dbcEntityTemplate().insert(new Item());
                    break;
                case "deferred":
                    function = deferred.get();
                    break;
                case "apply":
                    publisher = function.apply(connection);
                    break;
                default:
                    throw new IllegalArgumentException(step);
            }
        }
    }

    /** A subscriber that ignores what it is not interested in. */
    private abstract static class Signals implements CoreSubscriber<Object> {
        @Override
        public void onSubscribe(Subscription s) {
        }

        @Override
        public void onNext(Object o) {
        }

        @Override
        public void onError(Throwable t) {
        }

        @Override
        public void onComplete() {
        }
    }

    /**
     * @param kind the driver and its version family: {@code h2}, {@code pg-1.0}, {@code pg-1.1}, {@code mysql-1.0},
     *             {@code mysql-1.4} (with {@code -prepare}: server-prepared), {@code mariadb} (with {@code -failover},
     *             {@code -multi}, {@code -prepare}), {@code mssql} (with {@code -1.0.7}, {@code -cursor},
     *             {@code -prepared}), {@code oracle} (with {@code -call})
     */
    public static Object open(String kind) {
        MADE.clear();
        return new Session(kind);
    }

    /** Runs the steps on this thread. @return what the subscriber has seen up to now */
    public static String steps(Object session, String... steps) {
        for (String step : steps) {
            ((Session) session).step(step);
        }
        return ((Session) session).seen.toString();
    }

    /** @return the statement, the publisher and the result the application holds, and what the driver has made */
    public static Object[][] heldAndMade(Object session) {
        Session s = (Session) session;
        return new Object[][] {{s.statement, s.publisher, s.result}, MADE.toArray()};
    }

    /** One request of the application: a Span of the tests' own Probe. */
    public static Object request(Callable<?> body) throws Exception {
        return body.call();
    }

    public static Object pool(String name, int max) {
        return new ConnectionPool(new ConnectionPoolConfiguration(name, max));
    }

    public static void sizes(Object pool, int acquired, int idle, int pending) {
        ((ConnectionPool) pool).sizes(acquired, idle, pending);
    }
}
