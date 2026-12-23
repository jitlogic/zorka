package com.datastax.oss.driver.internal.core.cql;

import com.datastax.oss.driver.api.core.ConsistencyLevel;
import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.cql.BoundStatement;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;

/** Test stub named as the java-driver's {@code BoundStatement}; counts the values it decodes. */
public class DefaultBoundStatement implements BoundStatement {

    /** Stands for a variable that was never set. */
    public static final Object UNSET = new Object();

    private final PreparedStatement preparedStatement;
    private final CqlIdentifier keyspace;
    private final Object[] values;
    private int decoded;

    public DefaultBoundStatement(PreparedStatement preparedStatement, String keyspace, Object... values) {
        this.preparedStatement = preparedStatement;
        this.keyspace = CqlIdentifier.fromInternal(keyspace);
        this.values = values;
    }

    /** How often {@link #getObject} was called. */
    public int decoded() {
        return decoded;
    }

    @Override
    public PreparedStatement getPreparedStatement() {
        return preparedStatement;
    }

    @Override
    public int size() {
        return values.length;
    }

    @Override
    public boolean isSet(int i) {
        return values[i] != UNSET;
    }

    @Override
    public Object getObject(int i) {
        decoded++;
        if (values[i] == UNSET) {
            throw new IllegalStateException("not set: " + i);
        }
        return values[i];
    }

    @Override
    public CqlIdentifier getKeyspace() {
        return keyspace;
    }

    @Override
    public ConsistencyLevel getConsistencyLevel() {
        return null;
    }
}
