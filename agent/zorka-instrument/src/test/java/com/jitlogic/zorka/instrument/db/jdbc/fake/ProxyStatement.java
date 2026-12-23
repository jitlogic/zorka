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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/** A pool's statement of any kind: delegates. */
class ProxyStatement extends StatementStub implements CallableStatement {

    private final ProxyConnection connection;
    final Statement delegate;

    ProxyStatement(ProxyConnection connection, Statement delegate) {
        this.connection = connection;
        this.delegate = delegate;
    }

    private PreparedStatement prepared() {
        return (PreparedStatement) delegate;
    }

    @Override
    public Connection getConnection() {
        return connection;
    }

    @Override
    public boolean execute(String sql) throws SQLException {
        return delegate.execute(sql);
    }

    @Override
    public ResultSet executeQuery(String sql) throws SQLException {
        return ProxyResultSet.of(delegate.executeQuery(sql));
    }

    @Override
    public int executeUpdate(String sql) throws SQLException {
        return delegate.executeUpdate(sql);
    }

    @Override
    public boolean execute() throws SQLException {
        return prepared().execute();
    }

    @Override
    public ResultSet executeQuery() throws SQLException {
        return ProxyResultSet.of(prepared().executeQuery());
    }

    @Override
    public int executeUpdate() throws SQLException {
        return prepared().executeUpdate();
    }

    @Override
    public long executeLargeUpdate() throws SQLException {
        return prepared().executeLargeUpdate();
    }

    @Override
    public void addBatch(String sql) throws SQLException {
        delegate.addBatch(sql);
    }

    @Override
    public void addBatch() throws SQLException {
        prepared().addBatch();
    }

    @Override
    public void clearBatch() throws SQLException {
        delegate.clearBatch();
    }

    @Override
    public int[] executeBatch() throws SQLException {
        return delegate.executeBatch();
    }

    @Override
    public ResultSet getResultSet() throws SQLException {
        return ProxyResultSet.of(delegate.getResultSet());
    }

    @Override
    public void close() throws SQLException {
        delegate.close();
    }

    @Override
    public void setString(int index, String x) throws SQLException {
        prepared().setString(index, x);
    }

    @Override
    public void setString(String name, String x) throws SQLException {
        ((CallableStatement) delegate).setString(name, x);
    }

    @Override
    public void setNString(int index, String x) throws SQLException {
        prepared().setNString(index, x);
    }

    @Override
    public void setNString(String name, String x) throws SQLException {
        ((CallableStatement) delegate).setNString(name, x);
    }

    @Override
    public void setInt(int index, int x) throws SQLException {
        prepared().setInt(index, x);
    }

    @Override
    public void setInt(String name, int x) throws SQLException {
        ((CallableStatement) delegate).setInt(name, x);
    }

    @Override
    public void setLong(int index, long x) throws SQLException {
        prepared().setLong(index, x);
    }

    @Override
    public void setLong(String name, long x) throws SQLException {
        ((CallableStatement) delegate).setLong(name, x);
    }

    @Override
    public void setShort(int index, short x) throws SQLException {
        prepared().setShort(index, x);
    }

    @Override
    public void setShort(String name, short x) throws SQLException {
        ((CallableStatement) delegate).setShort(name, x);
    }

    @Override
    public void setByte(int index, byte x) throws SQLException {
        prepared().setByte(index, x);
    }

    @Override
    public void setByte(String name, byte x) throws SQLException {
        ((CallableStatement) delegate).setByte(name, x);
    }

    @Override
    public void setBoolean(int index, boolean x) throws SQLException {
        prepared().setBoolean(index, x);
    }

    @Override
    public void setBoolean(String name, boolean x) throws SQLException {
        ((CallableStatement) delegate).setBoolean(name, x);
    }

    @Override
    public void setDouble(int index, double x) throws SQLException {
        prepared().setDouble(index, x);
    }

    @Override
    public void setDouble(String name, double x) throws SQLException {
        ((CallableStatement) delegate).setDouble(name, x);
    }

    @Override
    public void setFloat(int index, float x) throws SQLException {
        prepared().setFloat(index, x);
    }

    @Override
    public void setFloat(String name, float x) throws SQLException {
        ((CallableStatement) delegate).setFloat(name, x);
    }

    @Override
    public void setBigDecimal(int index, java.math.BigDecimal x) throws SQLException {
        prepared().setBigDecimal(index, x);
    }

    @Override
    public void setBigDecimal(String name, java.math.BigDecimal x) throws SQLException {
        ((CallableStatement) delegate).setBigDecimal(name, x);
    }

    @Override
    public void setDate(int index, java.sql.Date x) throws SQLException {
        prepared().setDate(index, x);
    }

    @Override
    public void setDate(String name, java.sql.Date x) throws SQLException {
        ((CallableStatement) delegate).setDate(name, x);
    }

    @Override
    public void setTime(int index, java.sql.Time x) throws SQLException {
        prepared().setTime(index, x);
    }

    @Override
    public void setTime(String name, java.sql.Time x) throws SQLException {
        ((CallableStatement) delegate).setTime(name, x);
    }

    @Override
    public void setTimestamp(int index, java.sql.Timestamp x) throws SQLException {
        prepared().setTimestamp(index, x);
    }

    @Override
    public void setTimestamp(String name, java.sql.Timestamp x) throws SQLException {
        ((CallableStatement) delegate).setTimestamp(name, x);
    }

    @Override
    public void setObject(int index, Object x) throws SQLException {
        prepared().setObject(index, x);
    }

    @Override
    public void setObject(String name, Object x) throws SQLException {
        ((CallableStatement) delegate).setObject(name, x);
    }

    @Override
    public void setNull(int index, int type) throws SQLException {
        prepared().setNull(index, type);
    }

    @Override
    public void setNull(String name, int type) throws SQLException {
        ((CallableStatement) delegate).setNull(name, type);
    }

    @Override
    public void setDate(int index, java.sql.Date x, java.util.Calendar cal) throws SQLException {
        prepared().setDate(index, x, cal);
    }

    @Override
    public void setObject(int index, Object x, int sqlType) throws SQLException {
        prepared().setObject(index, x, sqlType);
    }

    @Override
    public void setFetchSize(int rows) throws SQLException {
        delegate.setFetchSize(rows);
    }

    @Override
    public void setMaxRows(int max) throws SQLException {
        delegate.setMaxRows(max);
    }

    @Override
    public void setQueryTimeout(int seconds) throws SQLException {
        delegate.setQueryTimeout(seconds);
    }

    @Override
    public void clearParameters() throws SQLException {
        prepared().clearParameters();
    }

    @Override
    public String toString() {
        throw new AssertionError("toString() of a statement may show bind values");
    }
}
