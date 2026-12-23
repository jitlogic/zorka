package com.datastax.oss.driver.api.core.cql;

/** Test stub named as the Cassandra java-driver's batch. */
public interface BatchStatement extends Statement<BatchStatement>, Iterable<BatchableStatement<?>> {
    int size();
}
