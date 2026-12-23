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

import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

/** The application of the dispatch tests; called through {@code TransformingLoader.call} with JDK types only. */
public final class JdbcScenarios {

    private JdbcScenarios() {
    }

    /**
     * @param source {@code pool} (connections opened before, URL getter), {@code opaque} (the same without the getter),
     *               {@code delegating} (a data source around one that opens connections), {@code driver} (no pool)
     */
    public static Object source(String source, String url) {
        if ("pool".equals(source) || "opaque".equals(source)) {
            return new FakePool(url, "pool".equals(source));
        }
        DelegatingDataSource.Opening opening = new DelegatingDataSource.Opening(url);
        return "driver".equals(source) ? opening : new DelegatingDataSource(opening);
    }

    public static Object connection(Object source) throws SQLException {
        return ((DataSource) source).getConnection();
    }

    /** Has every later execution, commit and rollback on the connection last opened fail. */
    public static void fail(Object source, SQLException failure) {
        (source instanceof FakePool ? ((FakePool) source).physical : ((DelegatingDataSource.Opening) source).last)
            .failure = failure;
    }

    /** Borrows a connection and runs one kind of call on it {@code times} times. @return what each call returned */
    public static List<Object> run(Object source, String kind, String sql, int times) throws SQLException {
        List<Object> ret = new ArrayList<Object>();
        for (int i = 0; i < times; i++) {
            ret.add(call((Connection) connection(source), kind, sql));
        }
        return ret;
    }

    public static Object call(Object connection, String kind, String sql) throws SQLException {
        Connection c = (Connection) connection;
        switch (kind) {
            case "execute(String)":
                return c.createStatement().execute(sql);
            case "executeQuery(String)":
                return c.createStatement(1003, 1007).executeQuery(sql);
            case "executeUpdate(String)":
                return c.createStatement().executeUpdate(sql);
            case "executeQuery()":
                return c.prepareStatement(sql).executeQuery();
            case "executeUpdate()":
                return c.prepareStatement(sql).executeUpdate();
            case "executeLargeUpdate()":
                return c.prepareStatement(sql).executeLargeUpdate();
            case "call":
                CallableStatement call = c.prepareCall(sql);
                return call.execute();
            case "batch":
                PreparedStatement p = c.prepareStatement(sql);
                for (int i = 0; i < 10; i++) {
                    p.addBatch();
                }
                return p.executeBatch();
            case "batch(String)":
                Statement s = c.createStatement();
                for (String part : sql.split(";")) {
                    s.addBatch(part);
                }
                return s.executeBatch();
            case "commit":
                c.commit();
                return null;
            case "rollback":
                c.rollback();
                return null;
            case "rollback(Savepoint)":
                c.rollback(null);
                return null;
            default:
                throw new IllegalArgumentException(kind);
        }
    }

    /** Calls the driver's own {@code executeWithFlags} on a statement of its own, not through JDBC. */
    public static Object executeWithFlags(Object connection) throws SQLException {
        return ((DriverStatement) ((Connection) connection).prepareStatement("SELECT 1")).executeWithFlags(0);
    }
}
