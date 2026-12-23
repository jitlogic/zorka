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
package com.jitlogic.zorka.instrument.db.jdbc.fake;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** An application that reads result sets; called through {@code TransformingLoader.call} with JDK types only. */
public final class RowsScenarios {

    private RowsScenarios() {
    }

    /** Has the result sets of later executions on a connection of a pool or of the driver have {@code rows} rows. */
    public static void rows(Object source, Object connection, int rows) {
        (connection instanceof FakeConnection ? (FakeConnection) connection : ((FakePool) source).physical)
            .resultRows = rows;
    }

    public static Object statement(Object connection) throws SQLException {
        return ((Connection) connection).createStatement();
    }

    /** {@code executeQuery}: of the prepared statement when {@code sql} is null. */
    public static Object query(Object statement, String sql) throws SQLException {
        return sql == null ? ((PreparedStatement) statement).executeQuery() : ((Statement) statement).executeQuery(sql);
    }

    /** {@code execute} and then {@code getResultSet}. */
    public static Object executeThenGet(Object statement, String sql) throws SQLException {
        if (sql == null) {
            ((PreparedStatement) statement).execute();
        } else {
            ((Statement) statement).execute(sql);
        }
        return ((Statement) statement).getResultSet();
    }

    public static Object resultSet(Object statement) throws SQLException {
        return ((Statement) statement).getResultSet();
    }

    /** @return the rows read: until {@code next()} returns false, or {@code max} of them */
    public static int read(Object resultSet, int max) throws SQLException {
        ResultSet rs = (ResultSet) resultSet;
        int n = 0;
        while (n < max && rs.next()) {
            n++;
        }
        return n;
    }

    public static boolean next(Object resultSet) throws SQLException {
        return ((ResultSet) resultSet).next();
    }

    public static void close(Object closeable) throws Exception {
        if (closeable instanceof ResultSet) {
            ((ResultSet) closeable).close();
        } else {
            ((Statement) closeable).close();
        }
    }

    /** A result set no execution returned, as of metadata or generated keys. */
    public static Object unasked(Object connection, int rows) {
        return new FakeResultSet((FakeConnection) connection, rows);
    }
}
