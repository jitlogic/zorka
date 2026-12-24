package org.neo4j.driver.internal.async;

import org.neo4j.driver.Query;
import org.neo4j.driver.TransactionConfig;
import org.neo4j.driver.internal.adaptedbolt.DriverBoltConnection;
import org.neo4j.driver.internal.adaptedbolt.DriverResponseHandler;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * Test stub of the auto-commit entry points, with the signatures of both generations. What a run does with its query
 * is the {@code wire} of the test.
 */
public class NetworkSession {

    private final Consumer<Query> wire;

    public NetworkSession(Consumer<Query> wire) {
        this.wire = wire;
    }

    private <T> CompletionStage<T> send(Query query) {
        wire.accept(query);
        return new CompletableFuture<T>();
    }

    public CompletionStage<Object> runAsync(Query query, TransactionConfig config) {
        return send(query);
    }

    public CompletionStage<Object> runAsync(Query query, TransactionConfig config, Object observation, Class<?> type) {
        return send(query);
    }

    public CompletionStage<Object> runRx(Query query, TransactionConfig config, CompletionStage<Object> cursor) {
        return send(query);
    }

    public CompletionStage<Object> runRx(Query query, TransactionConfig config, CompletionStage<Object> cursor,
            Object observation) {
        return send(query);
    }

    /** The handler of an rx auto-commit run of generation B. */
    public static class RunRxResponseHandler implements DriverResponseHandler {

        private final DriverBoltConnection connection;
        private final Query query;

        public RunRxResponseHandler(DriverBoltConnection connection, Query query) {
            this.connection = connection;
            this.query = query;
        }

        @Override
        public void onRunSummary(Object summary) {
        }

        @Override
        public void onError(Throwable throwable) {
        }

        @Override
        public void onIgnored() {
        }
    }
}
