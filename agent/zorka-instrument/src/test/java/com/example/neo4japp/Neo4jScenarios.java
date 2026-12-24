package com.example.neo4japp;

import org.neo4j.driver.Query;
import org.neo4j.driver.TransactionConfig;
import org.neo4j.driver.Value;
import org.neo4j.driver.exceptions.ClientException;
import org.neo4j.driver.exceptions.ServiceUnavailableException;
import org.neo4j.driver.internal.adaptedbolt.DelegatingBoltConnection;
import org.neo4j.driver.internal.adaptedbolt.DriverBoltConnection;
import org.neo4j.driver.internal.adaptedbolt.DriverResponseHandler;
import org.neo4j.driver.internal.async.NetworkSession;
import org.neo4j.driver.internal.async.UnmanagedTransaction;
import org.neo4j.driver.internal.cursor.ResultCursorImpl;
import org.neo4j.driver.internal.BoltServerAddress;
import org.neo4j.driver.internal.handlers.RunResponseHandler;
import org.neo4j.driver.internal.messaging.BoltProtocol;
import org.neo4j.driver.internal.messaging.v3.BoltProtocolV3;
import org.neo4j.driver.internal.spi.Connection;
import org.springframework.data.neo4j.core.Neo4jTemplate;

import java.lang.reflect.InvocationTargetException;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Runs through the Neo4j driver fakes, playing the Netty thread; the tests reach them through
 * {@code TransformingLoader.call} with JDK types only.
 */
public final class Neo4jScenarios {

    /** Every driver-made exception, and the server's, quotes this. */
    public static final String SECRET = "secret-value-1";

    public static final String SYNTAX_ERROR = "Neo.ClientError.Statement.SyntaxError";

    private static final BoltProtocol PROTOCOL = new BoltProtocolV3();
    private static final Connection CONNECTION = () -> new BoltServerAddress("neo-1", 7687);

    /** Reads of parameter values through the driver's {@code Value}. */
    private static final AtomicInteger READS = new AtomicInteger();

    private Neo4jScenarios() {
    }

    /** A query whose one handler is kept for the outcome, built where the test says. */
    private static final class Run {

        private final String api;
        private final boolean handlerOnIoThread;
        private final Query query;
        private DriverResponseHandler handler;
        private RuntimeException thrown;

        Run(String api, boolean handlerOnIoThread, Query query) {
            this.api = api;
            this.handlerOnIoThread = handlerOnIoThread;
            this.query = query;
        }

        private DriverResponseHandler handler() {
            DriverBoltConnection connection = DelegatingBoltConnection.connection("neo-1", 7687);
            if (api.startsWith("tx-rx")) {
                return UnmanagedTransaction.rxHandler(connection, query);
            }
            if (api.startsWith("rx")) {
                return new NetworkSession.RunRxResponseHandler(connection, query);
            }
            return new ResultCursorImpl(connection, query);
        }

        /** Generation A: the protocol sends the run and builds its handler. */
        private void send() {
            RunResponseHandler sent = api.contains("tx")
                    ? PROTOCOL.runInUnmanagedTransaction(CONNECTION, query, new Object(), 1000)
                    : PROTOCOL.runInAutoCommitTransaction(CONNECTION, query);
            handler = generationA(sent);
        }

        private void build() {
            if (api.startsWith("a-")) {
                send();
            } else {
                handler = handler();
            }
        }

        /** The run call of the application's thread. */
        void start() {
            Consumer<Query> wire = q -> {
                if (thrown != null) {
                    throw thrown;
                }
                if (!handlerOnIoThread) {
                    build();
                }
            };
            NetworkSession session = new NetworkSession(wire);
            UnmanagedTransaction tx = new UnmanagedTransaction(wire);
            TransactionConfig config = new TransactionConfig();
            switch (api.startsWith("a-") ? api.substring(2) : api) {
                case "auto":
                    session.runAsync(query, config);
                    break;
                case "auto6":
                    session.runAsync(query, config, null, null);
                    break;
                case "rx":
                    session.runRx(query, config, null);
                    break;
                case "rx6":
                    session.runRx(query, config, null, null);
                    break;
                case "tx":
                    tx.runAsync(query);
                    break;
                case "tx6":
                    tx.runAsync(query, null, null);
                    break;
                case "tx-rx":
                    tx.runRx(query);
                    break;
                case "tx-rx6":
                    tx.runRx(query, null);
                    break;
                default:
                    throw new IllegalArgumentException(api);
            }
        }

        /** The outcomes, on another thread. */
        void end(String... ends) {
            io(() -> {
                if (handler == null) {
                    build();
                }
                for (String e : ends) {
                    switch (e) {
                        case "success":
                            handler.onRunSummary(new Object());
                            break;
                        case "error":
                            handler.onError(syntaxError());
                            break;
                        case "unavailable":
                            handler.onError(new ServiceUnavailableException("no server for " + SECRET));
                            break;
                        case "ignored":
                            handler.onIgnored();
                            break;
                        default:
                            throw new IllegalArgumentException(e);
                    }
                }
            });
        }
    }

    /** The outcome of a handler of generation A in the terms of generation B. */
    private static DriverResponseHandler generationA(final RunResponseHandler handler) {
        return new DriverResponseHandler() {
            @Override
            public void onRunSummary(Object summary) {
                handler.onSuccess(Collections.emptyMap());
            }

            @Override
            public void onError(Throwable throwable) {
                handler.onFailure(throwable);
            }

            @Override
            public void onIgnored() {
                throw new UnsupportedOperationException("generation A reports an ignored run as a failure");
            }
        };
    }

    private static ClientException syntaxError() {
        return new ClientException(SYNTAX_ERROR, "Invalid input near '" + SECRET + "'");
    }

    private static void io(Runnable r) {
        Throwable[] failure = new Throwable[1];
        Thread t = new Thread(r, "Neo4jDriverIO-1");
        t.setUncaughtExceptionHandler((thread, e) -> failure[0] = e);
        t.start();
        try {
            t.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (failure[0] != null) {
            throw new AssertionError(failure[0]);
        }
    }

    private static Query query(String cypher) {
        return new Query(cypher, new Parameters(Collections.<String, Object>emptyMap()));
    }

    /**
     * One run with these outcomes in turn.
     *
     * @param api {@code auto}, {@code rx}, {@code tx} or {@code tx-rx}, with a {@code 6} for the 6.x signature, or
     *            with {@code a-} for a driver of generation A
     */
    public static void run(String api, boolean handlerOnIoThread, String cypher, String... ends) {
        Run run = new Run(api, handlerOnIoThread, query(cypher));
        run.start();
        run.end(ends);
    }

    /** As the discovery of a cluster: a run sent through the protocol that no session began. */
    public static void routing(String cypher) {
        RunResponseHandler handler = PROTOCOL.runInAutoCommitTransaction(CONNECTION, query(cypher));
        handler.onSuccess(Collections.emptyMap());
    }

    /**
     * After a send through the protocol (that fails for {@code broken}), a run of the same query whose handler is
     * built outside the protocol: it has no query of the thread to take.
     */
    public static void handlerAfterSend(String cypher) {
        Query query = query(cypher);
        try {
            PROTOCOL.runInAutoCommitTransaction(CONNECTION, query);
        } catch (IllegalStateException e) {
            if (!"broken".equals(cypher)) {
                throw e;
            }
        }
        new NetworkSession(q -> { }).runAsync(query, new TransactionConfig());
        new RunResponseHandler(CONNECTION).onSuccess(Collections.emptyMap());
    }

    /** A run call that throws: the application gets the very exception. */
    public static void failingRun(String api, String cypher) {
        Run run = new Run(api, false, query(cypher));
        ClientException thrown = syntaxError();
        run.thrown = thrown;
        try {
            run.start();
        } catch (ClientException e) {
            if (e == thrown) {
                return;
            }
        }
        throw new AssertionError("the exception of the run changed");
    }

    /** Two queries that are equal but not the same, in flight together: the first succeeds, the second fails. */
    public static void equalQueries(String api, String cypher) {
        Parameters none = new Parameters(Collections.<String, Object>emptyMap());
        Query a = new Query(cypher, none);
        Query b = new Query(cypher, none);
        if (!a.equals(b)) {
            throw new AssertionError("not equal");
        }
        Run first = new Run(api, false, a);
        Run second = new Run(api, false, b);
        first.start();
        second.start();
        first.end("success");
        second.end("error");
    }

    /** A successful run of a query whose members all throw. */
    public static void hostileRun(String api) {
        Run run = new Run(api, false, new Query(null, null) {
            @Override
            public String text() {
                throw new IllegalStateException("fault");
            }

            @Override
            public Value parameters() {
                return new Scalar(null);
            }
        });
        run.start();
        run.end("success");
    }

    /** One successful run with these parameters; returns how often a value was read. */
    public static int runWithParameters(String api, String cypher, Map<String, Object> parameters) {
        READS.set(0);
        Run run = new Run(api, false, new Query(cypher, new Parameters(parameters)));
        run.start();
        run.end("success");
        return READS.get();
    }

    /**
     * One call of a method of the template, each of whose queries runs and succeeds.
     *
     * @param fails the query of the method is not sent: the run throws
     */
    public static void template(String method, boolean fails) {
        Neo4jTemplate template = new Neo4jTemplate(() -> {
            if (fails) {
                throw new IllegalStateException("application");
            }
            run("auto", false, "MATCH (n) RETURN n", "success");
        });
        try {
            Neo4jTemplate.class.getMethod(method).invoke(template);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException) {
                throw (RuntimeException) e.getCause();
            }
            throw new IllegalStateException(e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A request of the application, traced by the test as the parent of what is run inside. */
    public static void request(Runnable inside) {
        inside.run();
    }

    /** The driver's {@code Value} of the parameters of a query. */
    static final class Parameters implements Value {

        private final Map<String, Object> values;

        Parameters(Map<String, Object> values) {
            this.values = values;
        }

        @Override
        public Iterable<String> keys() {
            READS.incrementAndGet();
            return values.keySet();
        }

        @Override
        public Value get(String key) {
            READS.incrementAndGet();
            return new Scalar(values.get(key));
        }

        @Override
        public Object asObject() {
            READS.incrementAndGet();
            return values;
        }
    }

    /** One parameter value. */
    static final class Scalar implements Value {

        private final Object value;

        Scalar(Object value) {
            this.value = value;
        }

        @Override
        public Iterable<String> keys() {
            throw new IllegalStateException("not a map");
        }

        @Override
        public Value get(String key) {
            throw new IllegalStateException("not a map");
        }

        @Override
        public Object asObject() {
            READS.incrementAndGet();
            return value;
        }
    }
}
