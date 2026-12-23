package com.datastax.oss.driver.api.core.cql;

/** Test stub named as the Cassandra java-driver's prepared statement. */
public interface PreparedStatement {
    String getQuery();

    ColumnDefinitions getVariableDefinitions();

    ColumnDefinitions getResultSetDefinitions();
}
