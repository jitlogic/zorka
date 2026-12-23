package com.datastax.oss.driver.internal.core.cql;

import com.datastax.oss.driver.api.core.CqlIdentifier;
import com.datastax.oss.driver.api.core.cql.ColumnDefinition;
import com.datastax.oss.driver.api.core.cql.ColumnDefinitions;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** Test stub named as the java-driver's {@code PreparedStatement}. */
public class DefaultPreparedStatement implements PreparedStatement {

    /** Column definitions of one keyspace and table, or none. */
    private static final class Columns implements ColumnDefinitions {

        private final List<ColumnDefinition> columns;

        Columns(final String keyspace, final String table) {
            columns = table == null ? Collections.<ColumnDefinition>emptyList()
                : Collections.<ColumnDefinition>singletonList(new ColumnDefinition() {
                    @Override
                    public CqlIdentifier getKeyspace() {
                        return CqlIdentifier.fromInternal(keyspace);
                    }

                    @Override
                    public CqlIdentifier getTable() {
                        return CqlIdentifier.fromInternal(table);
                    }
                });
        }

        @Override
        public int size() {
            return columns.size();
        }

        @Override
        public Iterator<ColumnDefinition> iterator() {
            return columns.iterator();
        }
    }

    private final String query;
    private final ColumnDefinitions variables;
    private final ColumnDefinitions results;

    /** A null table stands for no variables or no result columns. */
    public DefaultPreparedStatement(String query, String keyspace, String variableTable, String resultTable) {
        this.query = query;
        this.variables = new Columns(keyspace, variableTable);
        this.results = new Columns(keyspace, resultTable);
    }

    @Override
    public String getQuery() {
        return query;
    }

    @Override
    public ColumnDefinitions getVariableDefinitions() {
        return variables;
    }

    @Override
    public ColumnDefinitions getResultSetDefinitions() {
        return results;
    }
}
