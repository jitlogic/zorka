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

import java.lang.reflect.InvocationTargetException;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

/** An application that binds parameters; called through {@code TransformingLoader.call} with JDK types only. */
public final class ParamsScenarios {

    private ParamsScenarios() {
    }

    public static Object connect(Object source) throws SQLException {
        return ((DataSource) source).getConnection();
    }

    public static Object prepare(Object connection, String sql) throws SQLException {
        return ((Connection) connection).prepareStatement(sql);
    }

    public static Object prepareCall(Object connection, String sql) throws SQLException {
        return ((Connection) connection).prepareCall(sql);
    }

    /**
     * Calls a setter through its JDBC interface.
     *
     * @param key  {@code Integer}: a form of {@code PreparedStatement}; {@code String}: a named one of
     *             {@code CallableStatement}
     * @param type the type of the value argument ({@code int} for {@code setNull})
     */
    public static void set(Object statement, String method, Object key, Class<?> type, Object value) throws Exception {
        Class<?> iface = key instanceof Integer ? PreparedStatement.class : CallableStatement.class;
        Class<?> keyType = key instanceof Integer ? int.class : String.class;
        try {
            iface.getMethod(method, keyType, type).invoke(statement, key, value);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof Error) {
                throw (Error) e.getCause();
            }
            throw (Exception) e.getCause();
        }
    }

    /** What may look like setting a value, and is none. */
    public static void others(Object statement, java.util.Date date) throws SQLException {
        PreparedStatement p = (PreparedStatement) statement;
        p.setFetchSize(10);
        p.setMaxRows(20);
        p.setQueryTimeout(30);
        p.setDate(1, new java.sql.Date(date.getTime()), java.util.Calendar.getInstance());
        p.setObject(2, "typed", java.sql.Types.VARCHAR);
    }

    public static int execute(Object statement) throws SQLException {
        return ((PreparedStatement) statement).executeUpdate();
    }

    public static void clearParameters(Object statement) throws SQLException {
        ((PreparedStatement) statement).clearParameters();
    }

    public static void addBatch(Object statement) throws SQLException {
        ((PreparedStatement) statement).addBatch();
    }

    public static int[] executeBatch(Object statement) throws SQLException {
        return ((PreparedStatement) statement).executeBatch();
    }

    public static void commit(Object connection) throws SQLException {
        ((Connection) connection).commit();
    }

    public static void rollback(Object connection) throws SQLException {
        ((Connection) connection).rollback();
    }

    /** @return the driver's statement behind a pool's one */
    public static Object driverOf(Object statement) {
        return ((ProxyStatement) statement).delegate;
    }

    /** @return the setter calls the driver's statement got */
    public static List<String> got(Object statement) {
        return ((FakePreparedStatement) driverOf(statement)).got;
    }
}
