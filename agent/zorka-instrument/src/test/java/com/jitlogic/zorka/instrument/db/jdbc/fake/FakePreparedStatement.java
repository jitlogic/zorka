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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Prepared and callable statement of the fake driver, a {@code java.sql.Statement} through a driver interface only. */
class FakePreparedStatement extends StatementStub implements DriverStatement {

    private final FakeConnection connection;
    private int batch;
    private ResultSet current;

    /** The setter calls (and {@code clearParameters}) the driver got: {@code <method> <parameter> <value>}. */
    final List<String> got = new ArrayList<String>();

    /** A bound object is never asked for its text. */
    private static Object shown(Object x) {
        return x == null || x instanceof String || x instanceof Number ? x : x.getClass().getName();
    }

    private void got(String call) throws SQLException {
        connection.executed();
        got.add(call);
    }

    FakePreparedStatement(FakeConnection connection) {
        this.connection = connection;
    }

    @Override
    public java.sql.Connection getConnection() {
        return connection;
    }

    @Override
    public boolean executeWithFlags(int flags) throws SQLException {
        connection.executed();
        return true;
    }

    @Override
    public boolean execute() throws SQLException {
        boolean ret = executeWithFlags(0);
        current = connection.result();
        return ret;
    }

    @Override
    public ResultSet executeQuery() throws SQLException {
        executeWithFlags(1);
        current = connection.result();
        // as HSQLDB does, by its own public method
        return getResultSet();
    }

    @Override
    public ResultSet getResultSet() {
        return current;
    }

    /** Closes its result set, as drivers do. */
    @Override
    public void close() throws SQLException {
        if (current != null) {
            current.close();
        }
    }

    @Override
    public int executeUpdate() throws SQLException {
        executeWithFlags(2);
        return FakeConnection.ROWS;
    }

    @Override
    public long executeLargeUpdate() throws SQLException {
        return executeUpdate() + FakeConnection.LARGE;
    }

    @Override
    public void addBatch() {
        batch++;
    }

    @Override
    public void clearBatch() {
        batch = 0;
    }

    @Override
    public int[] executeBatch() throws SQLException {
        int[] ret = new int[batch];
        for (int i = 0; i < batch; i++) {
            ret[i] = executeUpdate();
        }
        batch = 0;
        return ret;
    }

    @Override
    public void setString(int index, String x) throws SQLException {
        got("setString " + index + " " + x);
    }

    @Override
    public void setString(String name, String x) throws SQLException {
        got("setString " + name + " " + x);
    }

    @Override
    public void setNString(int index, String x) throws SQLException {
        got("setNString " + index + " " + x);
    }

    @Override
    public void setNString(String name, String x) throws SQLException {
        got("setNString " + name + " " + x);
    }

    @Override
    public void setInt(int index, int x) throws SQLException {
        got("setInt " + index + " " + x);
    }

    @Override
    public void setInt(String name, int x) throws SQLException {
        got("setInt " + name + " " + x);
    }

    @Override
    public void setLong(int index, long x) throws SQLException {
        got("setLong " + index + " " + x);
    }

    @Override
    public void setLong(String name, long x) throws SQLException {
        got("setLong " + name + " " + x);
    }

    @Override
    public void setShort(int index, short x) throws SQLException {
        got("setShort " + index + " " + x);
    }

    @Override
    public void setShort(String name, short x) throws SQLException {
        got("setShort " + name + " " + x);
    }

    @Override
    public void setByte(int index, byte x) throws SQLException {
        got("setByte " + index + " " + x);
    }

    @Override
    public void setByte(String name, byte x) throws SQLException {
        got("setByte " + name + " " + x);
    }

    @Override
    public void setBoolean(int index, boolean x) throws SQLException {
        got("setBoolean " + index + " " + x);
    }

    @Override
    public void setBoolean(String name, boolean x) throws SQLException {
        got("setBoolean " + name + " " + x);
    }

    @Override
    public void setDouble(int index, double x) throws SQLException {
        got("setDouble " + index + " " + x);
    }

    @Override
    public void setDouble(String name, double x) throws SQLException {
        got("setDouble " + name + " " + x);
    }

    @Override
    public void setFloat(int index, float x) throws SQLException {
        got("setFloat " + index + " " + x);
    }

    @Override
    public void setFloat(String name, float x) throws SQLException {
        got("setFloat " + name + " " + x);
    }

    @Override
    public void setBigDecimal(int index, java.math.BigDecimal x) throws SQLException {
        got("setBigDecimal " + index + " " + x);
    }

    @Override
    public void setBigDecimal(String name, java.math.BigDecimal x) throws SQLException {
        got("setBigDecimal " + name + " " + x);
    }

    @Override
    public void setDate(int index, java.sql.Date x) throws SQLException {
        got("setDate " + index + " " + x);
    }

    @Override
    public void setDate(String name, java.sql.Date x) throws SQLException {
        got("setDate " + name + " " + x);
    }

    @Override
    public void setTime(int index, java.sql.Time x) throws SQLException {
        got("setTime " + index + " " + x);
    }

    @Override
    public void setTime(String name, java.sql.Time x) throws SQLException {
        got("setTime " + name + " " + x);
    }

    @Override
    public void setTimestamp(int index, java.sql.Timestamp x) throws SQLException {
        got("setTimestamp " + index + " " + x);
    }

    @Override
    public void setTimestamp(String name, java.sql.Timestamp x) throws SQLException {
        got("setTimestamp " + name + " " + x);
    }

    @Override
    public void setObject(int index, Object x) throws SQLException {
        got("setObject " + index + " " + shown(x));
    }

    @Override
    public void setObject(String name, Object x) throws SQLException {
        got("setObject " + name + " " + shown(x));
    }

    @Override
    public void setNull(int index, int type) throws SQLException {
        got("setNull " + index + " " + type);
    }

    @Override
    public void setNull(String name, int type) throws SQLException {
        got("setNull " + name + " " + type);
    }

    @Override
    public void setDate(int index, java.sql.Date x, java.util.Calendar cal) throws SQLException {
        got("setDate " + index + " " + x);
    }

    @Override
    public void setObject(int index, Object x, int sqlType) throws SQLException {
        got("setObject " + index + " " + shown(x));
    }

    @Override
    public void setFetchSize(int rows) throws SQLException {
        got("setFetchSize " + rows);
    }

    @Override
    public void setMaxRows(int max) throws SQLException {
        got("setMaxRows " + max);
    }

    @Override
    public void setQueryTimeout(int seconds) throws SQLException {
        got("setQueryTimeout " + seconds);
    }

    @Override
    public void clearParameters() throws SQLException {
        got("clearParameters");
    }

    @Override
    public String toString() {
        throw new AssertionError("toString() of a statement may show bind values");
    }
}
