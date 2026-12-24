/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.cassandra;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;
import com.jitlogic.zorka.instrument.db.DbParams;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;

/**
 * What the Cassandra Probes read of a {@code Statement} of the java-driver (4.15 to 4.19), through {@link Dyn} and the
 * driver's public API only. A member that is missing or fails leaves its value out; no method throws.
 */
final class CassandraStatements {

    static final String TEXT = "db.query.text";
    static final String BATCH_SIZE = "db.operation.batch.size";
    static final String CONSISTENCY = "cassandra.consistency.level";

    private static final String CQL = "com.datastax.oss.driver.api.core.cql.";
    private static final TypeCheck SIMPLE = TypeCheck.of(CQL + "SimpleStatement");
    private static final TypeCheck BOUND = TypeCheck.of(CQL + "BoundStatement");
    private static final TypeCheck BATCH = TypeCheck.of(CQL + "BatchStatement");

    private final Dyn dyn;

    CassandraStatements(Dyn dyn) {
        this.dyn = dyn;
    }

    /**
     * Puts the attributes of a statement into the record, each in the field of its name: {@link #TEXT} (simple and
     * bound), {@link DbMetrics#OPERATION}, {@link DbMetrics#NAMESPACE} (of the statement, else of its first column,
     * else {@code sessionKeyspace}), {@link DbMetrics#COLLECTION} (bound only: of its first column),
     * {@link #BATCH_SIZE} and {@link #CONSISTENCY} (when set on the statement).
     *
     * @param sessionKeyspace {@code CqlIdentifier} or null
     */
    void read(Object statement, Object sessionKeyspace, Map<String, Object> rec) {
        boolean bound = BOUND.is(statement);
        boolean batch = BATCH.is(statement);
        if (!bound && !batch && !SIMPLE.is(statement)) {
            rec.put(DbMetrics.OPERATION, DbOperations.OTHER);
            rec.put(DbMetrics.NAMESPACE, identifier(sessionKeyspace));
            return;
        }
        Object prepared = bound ? dyn.call(statement, "getPreparedStatement") : null;
        if (batch) {
            rec.put(DbMetrics.OPERATION, batchOperation(statement));
            rec.put(BATCH_SIZE, dyn.call(statement, "size"));
        } else {
            String text = query(bound ? prepared : statement);
            rec.put(TEXT, text);
            rec.put(DbMetrics.OPERATION, DbOperations.of(text));
        }
        String keyspace = identifier(dyn.call(statement, "getKeyspace"));
        if (bound) {
            Object column = firstColumn(prepared);
            rec.put(DbMetrics.COLLECTION, identifier(dyn.call(column, "getTable")));
            if (keyspace == null) {
                keyspace = identifier(dyn.call(column, "getKeyspace"));
            }
        }
        rec.put(DbMetrics.NAMESPACE, keyspace != null ? keyspace : identifier(sessionKeyspace));
        Object level = dyn.call(dyn.call(statement, "getConsistencyLevel"), "name");
        if (level instanceof String) {
            rec.put(CONSISTENCY, ((String) level).toLowerCase(Locale.ROOT));
        }
    }

    /**
     * @return the values of a simple or bound statement (none for any other), by index or name; at most
     *         {@link DbParams#MAX_VALUES} are read, so that no value is decoded to be dropped, and an unset variable
     *         is left out
     */
    DbParams.Values params(Object statement) {
        DbParams.Values values = new DbParams.Values();
        try {
            if (SIMPLE.is(statement)) {
                Object positional = dyn.call(statement, "getPositionalValues");
                if (positional instanceof Collection) {
                    int i = 0;
                    for (Object v : (Collection<?>) positional) {
                        if (i == DbParams.MAX_VALUES) {
                            break;
                        }
                        values.set(i++, v);
                    }
                }
                Object named = dyn.call(statement, "getNamedValues");
                if (named instanceof Map) {
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) named).entrySet()) {
                        if (values.size() == DbParams.MAX_VALUES) {
                            break;
                        }
                        values.set(identifier(e.getKey()), e.getValue());
                    }
                }
            } else if (BOUND.is(statement)) {
                Object size = dyn.call(statement, "size");
                int n = size instanceof Integer ? Math.min((Integer) size, DbParams.MAX_VALUES) : 0;
                for (int i = 0; i < n; i++) {
                    if (Boolean.TRUE.equals(dyn.call(statement, "isSet", i))) {
                        values.set(i, dyn.call(statement, "getObject", i));
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            // a collection of the application that fails: the values read so far
        }
        return values;
    }

    /** The CQL of a simple statement or of a prepared statement, or null. */
    private String query(Object source) {
        Object query = dyn.call(source, "getQuery");
        return query instanceof String ? (String) query : null;
    }

    /** The CQL of a child of a batch: a bound statement's prepared statement, else the child itself. */
    private String text(Object child) {
        return query(BOUND.is(child) ? dyn.call(child, "getPreparedStatement") : child);
    }

    /** {@code BATCH <op>} when every child has the same operation, else {@code BATCH}. */
    private String batchOperation(Object batch) {
        String operation = null;
        String last = null;
        try {
            for (Object child : dyn.each(batch)) {
                String text = text(child);
                if (operation != null && text != null && text == last) {
                    continue; // the same prepared statement again
                }
                last = text;
                String op = DbOperations.of(text);
                if (operation != null && !operation.equals(op)) {
                    return DbOperations.BATCH;
                }
                operation = op;
            }
        } catch (RuntimeException | LinkageError e) {
            return DbOperations.BATCH;
        }
        return DbOperations.batch(operation);
    }

    /** The first variable of a prepared statement, else its first result column, else null. */
    private Object firstColumn(Object prepared) {
        Object column = first(dyn.call(prepared, "getVariableDefinitions"));
        return column != null ? column : first(dyn.call(prepared, "getResultSetDefinitions"));
    }

    private static Object first(Object columns) {
        try {
            if (columns instanceof Iterable) {
                for (Object c : (Iterable<?>) columns) {
                    return c;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            // no column
        }
        return null;
    }

    /** The unquoted name of a {@code CqlIdentifier}, or null. */
    private String identifier(Object id) {
        Object name = dyn.call(id, "asInternal");
        return name instanceof String ? (String) name : null;
    }
}
