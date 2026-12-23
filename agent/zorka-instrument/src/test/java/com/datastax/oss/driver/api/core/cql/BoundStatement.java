package com.datastax.oss.driver.api.core.cql;

/** Test stub named as the Cassandra java-driver's bound statement. */
public interface BoundStatement extends BatchableStatement<BoundStatement> {
    PreparedStatement getPreparedStatement();

    int size();

    boolean isSet(int i);

    Object getObject(int i);
}
