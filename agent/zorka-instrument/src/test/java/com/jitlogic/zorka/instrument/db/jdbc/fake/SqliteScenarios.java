package com.jitlogic.zorka.instrument.db.jdbc.fake;

import org.sqlite.jdbc4.JDBC4PreparedStatement;

import java.sql.Statement;

/**
 * Statements shaped like sqlite-jdbc's, with no connection; {@link ParamsScenarios} and {@link RowsScenarios} use
 * them.
 */
public final class SqliteScenarios {

    private SqliteScenarios() {
    }

    /** @param rows rows of the result set of each execution */
    public static Object prepared(int rows) {
        return new JDBC4PreparedStatement(rows);
    }

    /** @return the statement behind a pool's one */
    public static Object pooled(Object statement) {
        return new ProxyStatement(null, (Statement) statement);
    }
}
