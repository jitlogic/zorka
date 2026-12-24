package org.neo4j.driver.internal.messaging;

import org.neo4j.driver.Query;
import org.neo4j.driver.internal.handlers.RunResponseHandler;
import org.neo4j.driver.internal.spi.Connection;

/** Test stub: the two calls that send a run in generation A. */
public interface BoltProtocol {

    RunResponseHandler runInAutoCommitTransaction(Connection connection, Query query);

    RunResponseHandler runInUnmanagedTransaction(Connection connection, Query query, Object transaction, long fetch);
}
