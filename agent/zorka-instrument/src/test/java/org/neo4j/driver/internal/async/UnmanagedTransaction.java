package org.neo4j.driver.internal.async;

import org.neo4j.driver.Query;
import org.neo4j.driver.internal.adaptedbolt.DriverBoltConnection;
import org.neo4j.driver.internal.adaptedbolt.DriverResponseHandler;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Test stub of the transaction entry points, with the signatures of both generations. */
public class UnmanagedTransaction {

    private final Consumer<Query> wire;

    public UnmanagedTransaction(Consumer<Query> wire) {
        this.wire = wire;
    }

    private <T> CompletionStage<T> send(Query query) {
        wire.accept(query);
        return new CompletableFuture<T>();
    }

    public CompletionStage<Object> runAsync(Query query) {
        return send(query);
    }

    public CompletionStage<Object> runAsync(Query query, Object observation, Class<?> type) {
        return send(query);
    }

    public CompletionStage<Object> runRx(Query query) {
        return send(query);
    }

    public CompletionStage<Object> runRx(Query query, Object observation) {
        return send(query);
    }

    public static DriverResponseHandler rxHandler(DriverBoltConnection connection, Query query) {
        return new RunRxResponseHandler(connection, query);
    }

    /** Private with a private constructor, as in the driver. */
    private static final class RunRxResponseHandler implements DriverResponseHandler {

        private final DriverBoltConnection connection;
        private final Query query;

        private RunRxResponseHandler(DriverBoltConnection connection, Query query) {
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
