package com.datastax.oss.driver.internal.core.cql;

import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.cql.Statement;
import com.datastax.oss.driver.api.core.metadata.Node;
import com.datastax.oss.protocol.internal.Frame;
import com.datastax.oss.protocol.internal.response.Result;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Test stub named as the java-driver's handler of one request, with the order of the real constructor: the fields, the
 * timeout, then the throttler, which sends the request, so that the answer can come before the constructor returns.
 */
public class CqlRequestHandler {

    /** Test stub of the callback of one attempt, on one node. */
    private static class NodeResponseCallback {
        private final Node node;

        NodeResponseCallback(Node node) {
            this.node = node;
        }
    }

    private final Statement<?> initialStatement;
    private final CqlIdentifier keyspace;
    private final CompletableFuture<Object> result = new CompletableFuture<Object>();
    private final Object scheduledTimeout;

    /** @param throttler runs last in the constructor and may answer the request there */
    public CqlRequestHandler(Statement<?> statement, CqlIdentifier sessionKeyspace,
                             Consumer<CqlRequestHandler> throttler) {
        this.initialStatement = statement;
        this.keyspace = sessionKeyspace;
        this.scheduledTimeout = scheduleTimeout(Duration.ofSeconds(2));
        throttler.accept(this);
    }

    private Object scheduleTimeout(Duration timeout) {
        return timeout;
    }

    public CompletableFuture<Object> handle() {
        return result;
    }

    /** The node answers with rows. */
    public void answer(Node node) {
        setFinalResult(new Result() { }, new Frame(), true, new NodeResponseCallback(node));
    }

    /** The request fails; {@code node} is null when no node was reached. */
    public void fail(Throwable error, Node node) {
        setFinalError(initialStatement, error, node, -1);
    }

    private void setFinalResult(Result resultMessage, Frame responseFrame, boolean schemaInAgreement,
                                NodeResponseCallback callback) {
        result.complete(resultMessage);
    }

    private void setFinalError(Statement<?> statement, Throwable error, Node node, int execution) {
        result.completeExceptionally(error);
    }
}
