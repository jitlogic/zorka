package com.datastax.oss.driver.api.core.cql;

import com.datastax.oss.driver.api.core.CqlIdentifier;

/** Test stub named as the Cassandra java-driver's column definition. */
public interface ColumnDefinition {
    CqlIdentifier getKeyspace();

    CqlIdentifier getTable();
}
