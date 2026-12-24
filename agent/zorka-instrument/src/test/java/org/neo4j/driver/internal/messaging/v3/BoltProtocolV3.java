package org.neo4j.driver.internal.messaging.v3;

import org.neo4j.driver.Query;
import org.neo4j.driver.internal.handlers.RunResponseHandler;
import org.neo4j.driver.internal.messaging.BoltProtocol;
import org.neo4j.driver.internal.spi.Connection;

/** Test stub: builds the handler while it sends the run. A query named {@code broken} cannot be sent. */
public class BoltProtocolV3 implements BoltProtocol {

    @Override
    public RunResponseHandler runInAutoCommitTransaction(Connection connection, Query query) {
        return send(connection, query);
    }

    @Override
    public RunResponseHandler runInUnmanagedTransaction(Connection connection, Query query, Object transaction,
            long fetch) {
        return send(connection, query);
    }

    private RunResponseHandler send(Connection connection, Query query) {
        if ("broken".equals(query.text())) {
            throw new IllegalStateException("cannot send");
        }
        return new RunResponseHandler(connection);
    }
}
