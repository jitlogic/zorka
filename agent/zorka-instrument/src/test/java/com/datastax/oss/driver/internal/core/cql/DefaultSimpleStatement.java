package com.datastax.oss.driver.internal.core.cql;

import com.datastax.oss.driver.api.core.ConsistencyLevel;
import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.cql.SimpleStatement;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Test stub named as the java-driver's {@code SimpleStatement}. */
public class DefaultSimpleStatement implements SimpleStatement {

    private final String query;
    private final List<Object> positionalValues;
    private final Map<CqlIdentifier, Object> namedValues;
    private final CqlIdentifier keyspace;
    private final ConsistencyLevel consistencyLevel;

    public DefaultSimpleStatement(String query, List<Object> positionalValues, Map<CqlIdentifier, Object> namedValues,
                                  String keyspace, ConsistencyLevel consistencyLevel) {
        this.query = query;
        this.positionalValues = positionalValues;
        this.namedValues = namedValues;
        this.keyspace = CqlIdentifier.fromInternal(keyspace);
        this.consistencyLevel = consistencyLevel;
    }

    /** With positional values, no keyspace and no consistency level of its own. */
    public DefaultSimpleStatement(String query, Object... values) {
        this(query, Arrays.asList(values), Collections.<CqlIdentifier, Object>emptyMap(), null, null);
    }

    @Override
    public String getQuery() {
        return query;
    }

    @Override
    public List<Object> getPositionalValues() {
        return positionalValues;
    }

    @Override
    public Map<CqlIdentifier, Object> getNamedValues() {
        return namedValues;
    }

    @Override
    public CqlIdentifier getKeyspace() {
        return keyspace;
    }

    @Override
    public ConsistencyLevel getConsistencyLevel() {
        return consistencyLevel;
    }
}
