package org.sqlite.jdbc3;

import org.sqlite.jdbc4.JDBC4Statement;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;

/**
 * As sqlite-jdbc's class of this name: it declares the calls of a prepared statement (all setters but
 * {@code setNString}) and names no {@code java.sql} interface itself; only its subclass names
 * {@code PreparedStatement}.
 */
public abstract class JDBC3PreparedStatement extends JDBC4Statement {

    @Override
    public void setString(int index, String x) throws SQLException {
    }

    @Override
    public void setInt(int index, int x) throws SQLException {
    }

    @Override
    public void setLong(int index, long x) throws SQLException {
    }

    /** As the driver's: through {@code setInt}. */
    @Override
    public void setShort(int index, short x) throws SQLException {
        setInt(index, x);
    }

    @Override
    public void setByte(int index, byte x) throws SQLException {
    }

    @Override
    public void setBoolean(int index, boolean x) throws SQLException {
    }

    @Override
    public void setDouble(int index, double x) throws SQLException {
    }

    @Override
    public void setFloat(int index, float x) throws SQLException {
    }

    @Override
    public void setBigDecimal(int index, BigDecimal x) throws SQLException {
    }

    @Override
    public void setDate(int index, Date x) throws SQLException {
    }

    @Override
    public void setTime(int index, Time x) throws SQLException {
    }

    @Override
    public void setTimestamp(int index, Timestamp x) throws SQLException {
    }

    @Override
    public void setObject(int index, Object x) throws SQLException {
    }

    @Override
    public void setNull(int index, int type) throws SQLException {
    }

    @Override
    public void clearParameters() throws SQLException {
    }

    @Override
    public void addBatch() throws SQLException {
    }

    @Override
    public boolean execute() throws SQLException {
        run(rows);
        return true;
    }

    /** As the driver's: it asks itself for the result set. */
    @Override
    public ResultSet executeQuery() throws SQLException {
        run(rows);
        return getResultSet();
    }

    @Override
    public int executeUpdate() throws SQLException {
        return 3;
    }
}
