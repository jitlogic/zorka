package com.datastax.oss.driver.api.core.cql;

import com.datastax.oss.driver.api.core.CqlIdentifier;
import java.util.List;
import java.util.Map;

/** Test stub named as the Cassandra java-driver's one-off statement. */
public interface SimpleStatement extends BatchableStatement<SimpleStatement> {
    String getQuery();

    List<Object> getPositionalValues();

    Map<CqlIdentifier, Object> getNamedValues();
}
