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
 * Every method of {@code java.sql.CallableStatement}, failing: what the fakes do not override. It does not name it,
 * so that the jdbc Probes leave these methods alone.
 */
public abstract class StatementStub {

    private static UnsupportedOperationException stub() {
        return new UnsupportedOperationException("not faked");
    }

    public void addBatch() throws SQLException { throw stub(); }
    public void addBatch(String p0) throws SQLException { throw stub(); }
    public void cancel() throws SQLException { throw stub(); }
    public void clearBatch() throws SQLException { throw stub(); }
    public void clearParameters() throws SQLException { throw stub(); }
    public void clearWarnings() throws SQLException { throw stub(); }
    public void close() throws SQLException { throw stub(); }
    public void closeOnCompletion() throws SQLException { throw stub(); }
    public boolean execute() throws SQLException { throw stub(); }
    public boolean execute(String p0) throws SQLException { throw stub(); }
    public boolean execute(String p0, String[] p1) throws SQLException { throw stub(); }
    public boolean execute(String p0, int p1) throws SQLException { throw stub(); }
    public boolean execute(String p0, int[] p1) throws SQLException { throw stub(); }
    public int[] executeBatch() throws SQLException { throw stub(); }
    public java.sql.ResultSet executeQuery() throws SQLException { throw stub(); }
    public java.sql.ResultSet executeQuery(String p0) throws SQLException { throw stub(); }
    public int executeUpdate() throws SQLException { throw stub(); }
    public int executeUpdate(String p0) throws SQLException { throw stub(); }
    public int executeUpdate(String p0, String[] p1) throws SQLException { throw stub(); }
    public int executeUpdate(String p0, int p1) throws SQLException { throw stub(); }
    public int executeUpdate(String p0, int[] p1) throws SQLException { throw stub(); }
    public java.sql.Array getArray(String p0) throws SQLException { throw stub(); }
    public java.sql.Array getArray(int p0) throws SQLException { throw stub(); }
    public java.math.BigDecimal getBigDecimal(String p0) throws SQLException { throw stub(); }
    public java.math.BigDecimal getBigDecimal(int p0) throws SQLException { throw stub(); }
    public java.math.BigDecimal getBigDecimal(int p0, int p1) throws SQLException { throw stub(); }
    public java.sql.Blob getBlob(String p0) throws SQLException { throw stub(); }
    public java.sql.Blob getBlob(int p0) throws SQLException { throw stub(); }
    public boolean getBoolean(String p0) throws SQLException { throw stub(); }
    public boolean getBoolean(int p0) throws SQLException { throw stub(); }
    public byte getByte(String p0) throws SQLException { throw stub(); }
    public byte getByte(int p0) throws SQLException { throw stub(); }
    public byte[] getBytes(String p0) throws SQLException { throw stub(); }
    public byte[] getBytes(int p0) throws SQLException { throw stub(); }
    public java.io.Reader getCharacterStream(String p0) throws SQLException { throw stub(); }
    public java.io.Reader getCharacterStream(int p0) throws SQLException { throw stub(); }
    public java.sql.Clob getClob(String p0) throws SQLException { throw stub(); }
    public java.sql.Clob getClob(int p0) throws SQLException { throw stub(); }
    public java.sql.Connection getConnection() throws SQLException { throw stub(); }
    public java.sql.Date getDate(String p0) throws SQLException { throw stub(); }
    public java.sql.Date getDate(String p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Date getDate(int p0) throws SQLException { throw stub(); }
    public java.sql.Date getDate(int p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public double getDouble(String p0) throws SQLException { throw stub(); }
    public double getDouble(int p0) throws SQLException { throw stub(); }
    public int getFetchDirection() throws SQLException { throw stub(); }
    public int getFetchSize() throws SQLException { throw stub(); }
    public float getFloat(String p0) throws SQLException { throw stub(); }
    public float getFloat(int p0) throws SQLException { throw stub(); }
    public java.sql.ResultSet getGeneratedKeys() throws SQLException { throw stub(); }
    public int getInt(String p0) throws SQLException { throw stub(); }
    public int getInt(int p0) throws SQLException { throw stub(); }
    public long getLong(String p0) throws SQLException { throw stub(); }
    public long getLong(int p0) throws SQLException { throw stub(); }
    public int getMaxFieldSize() throws SQLException { throw stub(); }
    public int getMaxRows() throws SQLException { throw stub(); }
    public java.sql.ResultSetMetaData getMetaData() throws SQLException { throw stub(); }
    public boolean getMoreResults() throws SQLException { throw stub(); }
    public boolean getMoreResults(int p0) throws SQLException { throw stub(); }
    public java.io.Reader getNCharacterStream(String p0) throws SQLException { throw stub(); }
    public java.io.Reader getNCharacterStream(int p0) throws SQLException { throw stub(); }
    public java.sql.NClob getNClob(String p0) throws SQLException { throw stub(); }
    public java.sql.NClob getNClob(int p0) throws SQLException { throw stub(); }
    public String getNString(String p0) throws SQLException { throw stub(); }
    public String getNString(int p0) throws SQLException { throw stub(); }
    public Object getObject(String p0) throws SQLException { throw stub(); }
    public <T> T getObject(String p0, Class<T> p1) throws SQLException { throw stub(); }
    public Object getObject(String p0, java.util.Map<String, Class<?>> p1) throws SQLException { throw stub(); }
    public Object getObject(int p0) throws SQLException { throw stub(); }
    public <T> T getObject(int p0, Class<T> p1) throws SQLException { throw stub(); }
    public Object getObject(int p0, java.util.Map<String, Class<?>> p1) throws SQLException { throw stub(); }
    public java.sql.ParameterMetaData getParameterMetaData() throws SQLException { throw stub(); }
    public int getQueryTimeout() throws SQLException { throw stub(); }
    public java.sql.Ref getRef(String p0) throws SQLException { throw stub(); }
    public java.sql.Ref getRef(int p0) throws SQLException { throw stub(); }
    public java.sql.ResultSet getResultSet() throws SQLException { throw stub(); }
    public int getResultSetConcurrency() throws SQLException { throw stub(); }
    public int getResultSetHoldability() throws SQLException { throw stub(); }
    public int getResultSetType() throws SQLException { throw stub(); }
    public java.sql.RowId getRowId(String p0) throws SQLException { throw stub(); }
    public java.sql.RowId getRowId(int p0) throws SQLException { throw stub(); }
    public java.sql.SQLXML getSQLXML(String p0) throws SQLException { throw stub(); }
    public java.sql.SQLXML getSQLXML(int p0) throws SQLException { throw stub(); }
    public short getShort(String p0) throws SQLException { throw stub(); }
    public short getShort(int p0) throws SQLException { throw stub(); }
    public String getString(String p0) throws SQLException { throw stub(); }
    public String getString(int p0) throws SQLException { throw stub(); }
    public java.sql.Time getTime(String p0) throws SQLException { throw stub(); }
    public java.sql.Time getTime(String p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Time getTime(int p0) throws SQLException { throw stub(); }
    public java.sql.Time getTime(int p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(String p0) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(String p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(int p0) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(int p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.net.URL getURL(String p0) throws SQLException { throw stub(); }
    public java.net.URL getURL(int p0) throws SQLException { throw stub(); }
    public int getUpdateCount() throws SQLException { throw stub(); }
    public java.sql.SQLWarning getWarnings() throws SQLException { throw stub(); }
    public boolean isCloseOnCompletion() throws SQLException { throw stub(); }
    public boolean isClosed() throws SQLException { throw stub(); }
    public boolean isPoolable() throws SQLException { throw stub(); }
    public boolean isWrapperFor(Class<?> p0) throws SQLException { throw stub(); }
    public void registerOutParameter(String p0, int p1) throws SQLException { throw stub(); }
    public void registerOutParameter(String p0, int p1, String p2) throws SQLException { throw stub(); }
    public void registerOutParameter(String p0, int p1, int p2) throws SQLException { throw stub(); }
    public void registerOutParameter(int p0, int p1) throws SQLException { throw stub(); }
    public void registerOutParameter(int p0, int p1, String p2) throws SQLException { throw stub(); }
    public void registerOutParameter(int p0, int p1, int p2) throws SQLException { throw stub(); }
    public void setArray(int p0, java.sql.Array p1) throws SQLException { throw stub(); }
    public void setAsciiStream(String p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void setAsciiStream(String p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void setAsciiStream(String p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void setAsciiStream(int p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void setAsciiStream(int p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void setAsciiStream(int p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void setBigDecimal(String p0, java.math.BigDecimal p1) throws SQLException { throw stub(); }
    public void setBigDecimal(int p0, java.math.BigDecimal p1) throws SQLException { throw stub(); }
    public void setBinaryStream(String p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void setBinaryStream(String p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void setBinaryStream(String p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void setBinaryStream(int p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void setBinaryStream(int p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void setBinaryStream(int p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void setBlob(String p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void setBlob(String p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void setBlob(String p0, java.sql.Blob p1) throws SQLException { throw stub(); }
    public void setBlob(int p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void setBlob(int p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void setBlob(int p0, java.sql.Blob p1) throws SQLException { throw stub(); }
    public void setBoolean(String p0, boolean p1) throws SQLException { throw stub(); }
    public void setBoolean(int p0, boolean p1) throws SQLException { throw stub(); }
    public void setByte(String p0, byte p1) throws SQLException { throw stub(); }
    public void setByte(int p0, byte p1) throws SQLException { throw stub(); }
    public void setBytes(String p0, byte[] p1) throws SQLException { throw stub(); }
    public void setBytes(int p0, byte[] p1) throws SQLException { throw stub(); }
    public void setCharacterStream(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setCharacterStream(String p0, java.io.Reader p1, int p2) throws SQLException { throw stub(); }
    public void setCharacterStream(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setCharacterStream(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setCharacterStream(int p0, java.io.Reader p1, int p2) throws SQLException { throw stub(); }
    public void setCharacterStream(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setClob(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setClob(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setClob(String p0, java.sql.Clob p1) throws SQLException { throw stub(); }
    public void setClob(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setClob(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setClob(int p0, java.sql.Clob p1) throws SQLException { throw stub(); }
    public void setCursorName(String p0) throws SQLException { throw stub(); }
    public void setDate(String p0, java.sql.Date p1) throws SQLException { throw stub(); }
    public void setDate(String p0, java.sql.Date p1, java.util.Calendar p2) throws SQLException { throw stub(); }
    public void setDate(int p0, java.sql.Date p1) throws SQLException { throw stub(); }
    public void setDate(int p0, java.sql.Date p1, java.util.Calendar p2) throws SQLException { throw stub(); }
    public void setDouble(String p0, double p1) throws SQLException { throw stub(); }
    public void setDouble(int p0, double p1) throws SQLException { throw stub(); }
    public void setEscapeProcessing(boolean p0) throws SQLException { throw stub(); }
    public void setFetchDirection(int p0) throws SQLException { throw stub(); }
    public void setFetchSize(int p0) throws SQLException { throw stub(); }
    public void setFloat(String p0, float p1) throws SQLException { throw stub(); }
    public void setFloat(int p0, float p1) throws SQLException { throw stub(); }
    public void setInt(String p0, int p1) throws SQLException { throw stub(); }
    public void setInt(int p0, int p1) throws SQLException { throw stub(); }
    public void setLong(String p0, long p1) throws SQLException { throw stub(); }
    public void setLong(int p0, long p1) throws SQLException { throw stub(); }
    public void setMaxFieldSize(int p0) throws SQLException { throw stub(); }
    public void setMaxRows(int p0) throws SQLException { throw stub(); }
    public void setNCharacterStream(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setNCharacterStream(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setNCharacterStream(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setNCharacterStream(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setNClob(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setNClob(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setNClob(String p0, java.sql.NClob p1) throws SQLException { throw stub(); }
    public void setNClob(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void setNClob(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void setNClob(int p0, java.sql.NClob p1) throws SQLException { throw stub(); }
    public void setNString(String p0, String p1) throws SQLException { throw stub(); }
    public void setNString(int p0, String p1) throws SQLException { throw stub(); }
    public void setNull(String p0, int p1) throws SQLException { throw stub(); }
    public void setNull(String p0, int p1, String p2) throws SQLException { throw stub(); }
    public void setNull(int p0, int p1) throws SQLException { throw stub(); }
    public void setNull(int p0, int p1, String p2) throws SQLException { throw stub(); }
    public void setObject(String p0, Object p1) throws SQLException { throw stub(); }
    public void setObject(String p0, Object p1, int p2) throws SQLException { throw stub(); }
    public void setObject(String p0, Object p1, int p2, int p3) throws SQLException { throw stub(); }
    public void setObject(int p0, Object p1) throws SQLException { throw stub(); }
    public void setObject(int p0, Object p1, int p2) throws SQLException { throw stub(); }
    public void setObject(int p0, Object p1, int p2, int p3) throws SQLException { throw stub(); }
    public void setPoolable(boolean p0) throws SQLException { throw stub(); }
    public void setQueryTimeout(int p0) throws SQLException { throw stub(); }
    public void setRef(int p0, java.sql.Ref p1) throws SQLException { throw stub(); }
    public void setRowId(String p0, java.sql.RowId p1) throws SQLException { throw stub(); }
    public void setRowId(int p0, java.sql.RowId p1) throws SQLException { throw stub(); }
    public void setSQLXML(String p0, java.sql.SQLXML p1) throws SQLException { throw stub(); }
    public void setSQLXML(int p0, java.sql.SQLXML p1) throws SQLException { throw stub(); }
    public void setShort(String p0, short p1) throws SQLException { throw stub(); }
    public void setShort(int p0, short p1) throws SQLException { throw stub(); }
    public void setString(String p0, String p1) throws SQLException { throw stub(); }
    public void setString(int p0, String p1) throws SQLException { throw stub(); }
    public void setTime(String p0, java.sql.Time p1) throws SQLException { throw stub(); }
    public void setTime(String p0, java.sql.Time p1, java.util.Calendar p2) throws SQLException { throw stub(); }
    public void setTime(int p0, java.sql.Time p1) throws SQLException { throw stub(); }
    public void setTime(int p0, java.sql.Time p1, java.util.Calendar p2) throws SQLException { throw stub(); }
    public void setTimestamp(String p0, java.sql.Timestamp p1) throws SQLException { throw stub(); }
    public void setTimestamp(String p0, java.sql.Timestamp p1, java.util.Calendar p2) throws SQLException { throw stub(); }
    public void setTimestamp(int p0, java.sql.Timestamp p1) throws SQLException { throw stub(); }
    public void setTimestamp(int p0, java.sql.Timestamp p1, java.util.Calendar p2) throws SQLException { throw stub(); }
    public void setURL(String p0, java.net.URL p1) throws SQLException { throw stub(); }
    public void setURL(int p0, java.net.URL p1) throws SQLException { throw stub(); }
    public void setUnicodeStream(int p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public <T> T unwrap(Class<T> p0) throws SQLException { throw stub(); }
    public boolean wasNull() throws SQLException { throw stub(); }
}
