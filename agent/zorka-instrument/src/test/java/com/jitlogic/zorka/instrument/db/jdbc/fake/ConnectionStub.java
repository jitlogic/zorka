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

import java.sql.SQLException;

/**
 * Every method of {@code java.sql.Connection}, failing: what the fakes do not override. It does not name it,
 * so that the jdbc Probes leave these methods alone.
 */
abstract class ConnectionStub {

    private static UnsupportedOperationException stub() {
        return new UnsupportedOperationException("not faked");
    }

    public void abort(java.util.concurrent.Executor p0) throws SQLException { throw stub(); }
    public void clearWarnings() throws SQLException { throw stub(); }
    public void close() throws SQLException { throw stub(); }
    public void commit() throws SQLException { throw stub(); }
    public java.sql.Array createArrayOf(String p0, Object[] p1) throws SQLException { throw stub(); }
    public java.sql.Blob createBlob() throws SQLException { throw stub(); }
    public java.sql.Clob createClob() throws SQLException { throw stub(); }
    public java.sql.NClob createNClob() throws SQLException { throw stub(); }
    public java.sql.SQLXML createSQLXML() throws SQLException { throw stub(); }
    public java.sql.Statement createStatement() throws SQLException { throw stub(); }
    public java.sql.Statement createStatement(int p0, int p1) throws SQLException { throw stub(); }
    public java.sql.Statement createStatement(int p0, int p1, int p2) throws SQLException { throw stub(); }
    public java.sql.Struct createStruct(String p0, Object[] p1) throws SQLException { throw stub(); }
    public boolean getAutoCommit() throws SQLException { throw stub(); }
    public String getCatalog() throws SQLException { throw stub(); }
    public java.util.Properties getClientInfo() throws SQLException { throw stub(); }
    public String getClientInfo(String p0) throws SQLException { throw stub(); }
    public int getHoldability() throws SQLException { throw stub(); }
    public java.sql.DatabaseMetaData getMetaData() throws SQLException { throw stub(); }
    public int getNetworkTimeout() throws SQLException { throw stub(); }
    public String getSchema() throws SQLException { throw stub(); }
    public int getTransactionIsolation() throws SQLException { throw stub(); }
    public java.util.Map<String, Class<?>> getTypeMap() throws SQLException { throw stub(); }
    public java.sql.SQLWarning getWarnings() throws SQLException { throw stub(); }
    public boolean isClosed() throws SQLException { throw stub(); }
    public boolean isReadOnly() throws SQLException { throw stub(); }
    public boolean isValid(int p0) throws SQLException { throw stub(); }
    public boolean isWrapperFor(Class<?> p0) throws SQLException { throw stub(); }
    public String nativeSQL(String p0) throws SQLException { throw stub(); }
    public java.sql.CallableStatement prepareCall(String p0) throws SQLException { throw stub(); }
    public java.sql.CallableStatement prepareCall(String p0, int p1, int p2) throws SQLException { throw stub(); }
    public java.sql.CallableStatement prepareCall(String p0, int p1, int p2, int p3) throws SQLException { throw stub(); }
    public java.sql.PreparedStatement prepareStatement(String p0) throws SQLException { throw stub(); }
    public java.sql.PreparedStatement prepareStatement(String p0, String[] p1) throws SQLException { throw stub(); }
    public java.sql.PreparedStatement prepareStatement(String p0, int p1) throws SQLException { throw stub(); }
    public java.sql.PreparedStatement prepareStatement(String p0, int p1, int p2) throws SQLException { throw stub(); }
    public java.sql.PreparedStatement prepareStatement(String p0, int p1, int p2, int p3) throws SQLException { throw stub(); }
    public java.sql.PreparedStatement prepareStatement(String p0, int[] p1) throws SQLException { throw stub(); }
    public void releaseSavepoint(java.sql.Savepoint p0) throws SQLException { throw stub(); }
    public void rollback() throws SQLException { throw stub(); }
    public void rollback(java.sql.Savepoint p0) throws SQLException { throw stub(); }
    public void setAutoCommit(boolean p0) throws SQLException { throw stub(); }
    public void setCatalog(String p0) throws SQLException { throw stub(); }
    public void setClientInfo(String p0, String p1) { throw stub(); }
    public void setClientInfo(java.util.Properties p0) { throw stub(); }
    public void setHoldability(int p0) throws SQLException { throw stub(); }
    public void setNetworkTimeout(java.util.concurrent.Executor p0, int p1) throws SQLException { throw stub(); }
    public void setReadOnly(boolean p0) throws SQLException { throw stub(); }
    public java.sql.Savepoint setSavepoint() throws SQLException { throw stub(); }
    public java.sql.Savepoint setSavepoint(String p0) throws SQLException { throw stub(); }
    public void setSchema(String p0) throws SQLException { throw stub(); }
    public void setTransactionIsolation(int p0) throws SQLException { throw stub(); }
    public void setTypeMap(java.util.Map<String, Class<?>> p0) throws SQLException { throw stub(); }
    public <T> T unwrap(Class<T> p0) throws SQLException { throw stub(); }
}
