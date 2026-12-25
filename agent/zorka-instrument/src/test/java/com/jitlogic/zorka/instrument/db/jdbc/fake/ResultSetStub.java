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
 * Every method of {@code java.sql.ResultSet}, failing: what the fakes do not override. It does not name it, so that
 * the jdbc Probes leave these methods alone.
 */
public abstract class ResultSetStub {

    private static UnsupportedOperationException stub() {
        return new UnsupportedOperationException("not faked");
    }

    public boolean absolute(int p0) throws SQLException { throw stub(); }
    public void afterLast() throws SQLException { throw stub(); }
    public void beforeFirst() throws SQLException { throw stub(); }
    public void cancelRowUpdates() throws SQLException { throw stub(); }
    public void clearWarnings() throws SQLException { throw stub(); }
    public void close() throws SQLException { throw stub(); }
    public void deleteRow() throws SQLException { throw stub(); }
    public int findColumn(String p0) throws SQLException { throw stub(); }
    public boolean first() throws SQLException { throw stub(); }
    public java.sql.Array getArray(int p0) throws SQLException { throw stub(); }
    public java.sql.Array getArray(String p0) throws SQLException { throw stub(); }
    public java.io.InputStream getAsciiStream(int p0) throws SQLException { throw stub(); }
    public java.io.InputStream getAsciiStream(String p0) throws SQLException { throw stub(); }
    public java.math.BigDecimal getBigDecimal(int p0, int p1) throws SQLException { throw stub(); }
    public java.math.BigDecimal getBigDecimal(String p0, int p1) throws SQLException { throw stub(); }
    public java.math.BigDecimal getBigDecimal(int p0) throws SQLException { throw stub(); }
    public java.math.BigDecimal getBigDecimal(String p0) throws SQLException { throw stub(); }
    public java.io.InputStream getBinaryStream(int p0) throws SQLException { throw stub(); }
    public java.io.InputStream getBinaryStream(String p0) throws SQLException { throw stub(); }
    public java.sql.Blob getBlob(int p0) throws SQLException { throw stub(); }
    public java.sql.Blob getBlob(String p0) throws SQLException { throw stub(); }
    public boolean getBoolean(int p0) throws SQLException { throw stub(); }
    public boolean getBoolean(String p0) throws SQLException { throw stub(); }
    public byte getByte(int p0) throws SQLException { throw stub(); }
    public byte getByte(String p0) throws SQLException { throw stub(); }
    public byte[] getBytes(int p0) throws SQLException { throw stub(); }
    public byte[] getBytes(String p0) throws SQLException { throw stub(); }
    public java.io.Reader getCharacterStream(int p0) throws SQLException { throw stub(); }
    public java.io.Reader getCharacterStream(String p0) throws SQLException { throw stub(); }
    public java.sql.Clob getClob(int p0) throws SQLException { throw stub(); }
    public java.sql.Clob getClob(String p0) throws SQLException { throw stub(); }
    public int getConcurrency() throws SQLException { throw stub(); }
    public String getCursorName() throws SQLException { throw stub(); }
    public java.sql.Date getDate(int p0) throws SQLException { throw stub(); }
    public java.sql.Date getDate(String p0) throws SQLException { throw stub(); }
    public java.sql.Date getDate(int p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Date getDate(String p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public double getDouble(int p0) throws SQLException { throw stub(); }
    public double getDouble(String p0) throws SQLException { throw stub(); }
    public int getFetchDirection() throws SQLException { throw stub(); }
    public int getFetchSize() throws SQLException { throw stub(); }
    public float getFloat(int p0) throws SQLException { throw stub(); }
    public float getFloat(String p0) throws SQLException { throw stub(); }
    public int getHoldability() throws SQLException { throw stub(); }
    public int getInt(int p0) throws SQLException { throw stub(); }
    public int getInt(String p0) throws SQLException { throw stub(); }
    public long getLong(int p0) throws SQLException { throw stub(); }
    public long getLong(String p0) throws SQLException { throw stub(); }
    public java.sql.ResultSetMetaData getMetaData() throws SQLException { throw stub(); }
    public java.io.Reader getNCharacterStream(int p0) throws SQLException { throw stub(); }
    public java.io.Reader getNCharacterStream(String p0) throws SQLException { throw stub(); }
    public java.sql.NClob getNClob(int p0) throws SQLException { throw stub(); }
    public java.sql.NClob getNClob(String p0) throws SQLException { throw stub(); }
    public String getNString(int p0) throws SQLException { throw stub(); }
    public String getNString(String p0) throws SQLException { throw stub(); }
    public Object getObject(int p0) throws SQLException { throw stub(); }
    public Object getObject(String p0) throws SQLException { throw stub(); }
    public Object getObject(int p0, java.util.Map<String, Class<?>> p1) throws SQLException { throw stub(); }
    public Object getObject(String p0, java.util.Map<String, Class<?>> p1) throws SQLException { throw stub(); }
    public <T> T getObject(int p0, Class<T> p1) throws SQLException { throw stub(); }
    public <T> T getObject(String p0, Class<T> p1) throws SQLException { throw stub(); }
    public java.sql.Ref getRef(int p0) throws SQLException { throw stub(); }
    public java.sql.Ref getRef(String p0) throws SQLException { throw stub(); }
    public int getRow() throws SQLException { throw stub(); }
    public java.sql.RowId getRowId(int p0) throws SQLException { throw stub(); }
    public java.sql.RowId getRowId(String p0) throws SQLException { throw stub(); }
    public java.sql.SQLXML getSQLXML(int p0) throws SQLException { throw stub(); }
    public java.sql.SQLXML getSQLXML(String p0) throws SQLException { throw stub(); }
    public short getShort(int p0) throws SQLException { throw stub(); }
    public short getShort(String p0) throws SQLException { throw stub(); }
    public java.sql.Statement getStatement() throws SQLException { throw stub(); }
    public String getString(int p0) throws SQLException { throw stub(); }
    public String getString(String p0) throws SQLException { throw stub(); }
    public java.sql.Time getTime(int p0) throws SQLException { throw stub(); }
    public java.sql.Time getTime(String p0) throws SQLException { throw stub(); }
    public java.sql.Time getTime(int p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Time getTime(String p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(int p0) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(String p0) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(int p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public java.sql.Timestamp getTimestamp(String p0, java.util.Calendar p1) throws SQLException { throw stub(); }
    public int getType() throws SQLException { throw stub(); }
    public java.net.URL getURL(int p0) throws SQLException { throw stub(); }
    public java.net.URL getURL(String p0) throws SQLException { throw stub(); }
    public java.io.InputStream getUnicodeStream(int p0) throws SQLException { throw stub(); }
    public java.io.InputStream getUnicodeStream(String p0) throws SQLException { throw stub(); }
    public java.sql.SQLWarning getWarnings() throws SQLException { throw stub(); }
    public void insertRow() throws SQLException { throw stub(); }
    public boolean isAfterLast() throws SQLException { throw stub(); }
    public boolean isBeforeFirst() throws SQLException { throw stub(); }
    public boolean isClosed() throws SQLException { throw stub(); }
    public boolean isFirst() throws SQLException { throw stub(); }
    public boolean isLast() throws SQLException { throw stub(); }
    public boolean isWrapperFor(Class<?> p0) throws SQLException { throw stub(); }
    public boolean last() throws SQLException { throw stub(); }
    public void moveToCurrentRow() throws SQLException { throw stub(); }
    public void moveToInsertRow() throws SQLException { throw stub(); }
    public boolean next() throws SQLException { throw stub(); }
    public boolean previous() throws SQLException { throw stub(); }
    public void refreshRow() throws SQLException { throw stub(); }
    public boolean relative(int p0) throws SQLException { throw stub(); }
    public boolean rowDeleted() throws SQLException { throw stub(); }
    public boolean rowInserted() throws SQLException { throw stub(); }
    public boolean rowUpdated() throws SQLException { throw stub(); }
    public void setFetchDirection(int p0) throws SQLException { throw stub(); }
    public void setFetchSize(int p0) throws SQLException { throw stub(); }
    public <T> T unwrap(Class<T> p0) throws SQLException { throw stub(); }
    public void updateArray(int p0, java.sql.Array p1) throws SQLException { throw stub(); }
    public void updateArray(String p0, java.sql.Array p1) throws SQLException { throw stub(); }
    public void updateAsciiStream(int p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void updateAsciiStream(String p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void updateAsciiStream(int p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void updateAsciiStream(String p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void updateAsciiStream(int p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void updateAsciiStream(String p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void updateBigDecimal(int p0, java.math.BigDecimal p1) throws SQLException { throw stub(); }
    public void updateBigDecimal(String p0, java.math.BigDecimal p1) throws SQLException { throw stub(); }
    public void updateBinaryStream(int p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void updateBinaryStream(String p0, java.io.InputStream p1, int p2) throws SQLException { throw stub(); }
    public void updateBinaryStream(int p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void updateBinaryStream(String p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void updateBinaryStream(int p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void updateBinaryStream(String p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void updateBlob(int p0, java.sql.Blob p1) throws SQLException { throw stub(); }
    public void updateBlob(String p0, java.sql.Blob p1) throws SQLException { throw stub(); }
    public void updateBlob(int p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void updateBlob(String p0, java.io.InputStream p1, long p2) throws SQLException { throw stub(); }
    public void updateBlob(int p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void updateBlob(String p0, java.io.InputStream p1) throws SQLException { throw stub(); }
    public void updateBoolean(int p0, boolean p1) throws SQLException { throw stub(); }
    public void updateBoolean(String p0, boolean p1) throws SQLException { throw stub(); }
    public void updateByte(int p0, byte p1) throws SQLException { throw stub(); }
    public void updateByte(String p0, byte p1) throws SQLException { throw stub(); }
    public void updateBytes(int p0, byte[] p1) throws SQLException { throw stub(); }
    public void updateBytes(String p0, byte[] p1) throws SQLException { throw stub(); }
    public void updateCharacterStream(int p0, java.io.Reader p1, int p2) throws SQLException { throw stub(); }
    public void updateCharacterStream(String p0, java.io.Reader p1, int p2) throws SQLException { throw stub(); }
    public void updateCharacterStream(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateCharacterStream(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateCharacterStream(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateCharacterStream(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateClob(int p0, java.sql.Clob p1) throws SQLException { throw stub(); }
    public void updateClob(String p0, java.sql.Clob p1) throws SQLException { throw stub(); }
    public void updateClob(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateClob(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateClob(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateClob(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateDate(int p0, java.sql.Date p1) throws SQLException { throw stub(); }
    public void updateDate(String p0, java.sql.Date p1) throws SQLException { throw stub(); }
    public void updateDouble(int p0, double p1) throws SQLException { throw stub(); }
    public void updateDouble(String p0, double p1) throws SQLException { throw stub(); }
    public void updateFloat(int p0, float p1) throws SQLException { throw stub(); }
    public void updateFloat(String p0, float p1) throws SQLException { throw stub(); }
    public void updateInt(int p0, int p1) throws SQLException { throw stub(); }
    public void updateInt(String p0, int p1) throws SQLException { throw stub(); }
    public void updateLong(int p0, long p1) throws SQLException { throw stub(); }
    public void updateLong(String p0, long p1) throws SQLException { throw stub(); }
    public void updateNCharacterStream(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateNCharacterStream(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateNCharacterStream(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateNCharacterStream(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateNClob(int p0, java.sql.NClob p1) throws SQLException { throw stub(); }
    public void updateNClob(String p0, java.sql.NClob p1) throws SQLException { throw stub(); }
    public void updateNClob(int p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateNClob(String p0, java.io.Reader p1, long p2) throws SQLException { throw stub(); }
    public void updateNClob(int p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateNClob(String p0, java.io.Reader p1) throws SQLException { throw stub(); }
    public void updateNString(int p0, String p1) throws SQLException { throw stub(); }
    public void updateNString(String p0, String p1) throws SQLException { throw stub(); }
    public void updateNull(int p0) throws SQLException { throw stub(); }
    public void updateNull(String p0) throws SQLException { throw stub(); }
    public void updateObject(int p0, Object p1, int p2) throws SQLException { throw stub(); }
    public void updateObject(int p0, Object p1) throws SQLException { throw stub(); }
    public void updateObject(String p0, Object p1, int p2) throws SQLException { throw stub(); }
    public void updateObject(String p0, Object p1) throws SQLException { throw stub(); }
    public void updateObject(int p0, Object p1, java.sql.SQLType p2, int p3) throws SQLException { throw stub(); }
    public void updateObject(String p0, Object p1, java.sql.SQLType p2, int p3) throws SQLException { throw stub(); }
    public void updateObject(int p0, Object p1, java.sql.SQLType p2) throws SQLException { throw stub(); }
    public void updateObject(String p0, Object p1, java.sql.SQLType p2) throws SQLException { throw stub(); }
    public void updateRef(int p0, java.sql.Ref p1) throws SQLException { throw stub(); }
    public void updateRef(String p0, java.sql.Ref p1) throws SQLException { throw stub(); }
    public void updateRow() throws SQLException { throw stub(); }
    public void updateRowId(int p0, java.sql.RowId p1) throws SQLException { throw stub(); }
    public void updateRowId(String p0, java.sql.RowId p1) throws SQLException { throw stub(); }
    public void updateSQLXML(int p0, java.sql.SQLXML p1) throws SQLException { throw stub(); }
    public void updateSQLXML(String p0, java.sql.SQLXML p1) throws SQLException { throw stub(); }
    public void updateShort(int p0, short p1) throws SQLException { throw stub(); }
    public void updateShort(String p0, short p1) throws SQLException { throw stub(); }
    public void updateString(int p0, String p1) throws SQLException { throw stub(); }
    public void updateString(String p0, String p1) throws SQLException { throw stub(); }
    public void updateTime(int p0, java.sql.Time p1) throws SQLException { throw stub(); }
    public void updateTime(String p0, java.sql.Time p1) throws SQLException { throw stub(); }
    public void updateTimestamp(int p0, java.sql.Timestamp p1) throws SQLException { throw stub(); }
    public void updateTimestamp(String p0, java.sql.Timestamp p1) throws SQLException { throw stub(); }
    public boolean wasNull() throws SQLException { throw stub(); }
}
