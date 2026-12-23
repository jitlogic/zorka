package com.datastax.oss.driver.internal.core.cql;

import com.datastax.oss.driver.api.core.ConsistencyLevel;
import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.cql.BatchStatement;
import com.datastax.oss.driver.api.core.cql.BatchableStatement;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

/** Test stub named as the java-driver's {@code BatchStatement}. */
public class DefaultBatchStatement implements BatchStatement {

    private final List<BatchableStatement<?>> statements;

    public DefaultBatchStatement(BatchableStatement<?>... statements) {
        this.statements = Arrays.asList(statements);
    }

    @Override
    public int size() {
        return statements.size();
    }

    @Override
    public Iterator<BatchableStatement<?>> iterator() {
        return statements.iterator();
    }

    @Override
    public CqlIdentifier getKeyspace() {
        return null;
    }

    @Override
    public ConsistencyLevel getConsistencyLevel() {
        return null;
    }
}
