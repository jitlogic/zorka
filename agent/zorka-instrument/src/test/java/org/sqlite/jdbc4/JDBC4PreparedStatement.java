package org.sqlite.jdbc4;

import org.sqlite.jdbc3.JDBC3PreparedStatement;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;

/**
 * As sqlite-jdbc's class of this name: it names the interface, and of the setters declares {@code setNString}, which
 * only throws, as the driver's does.
 */
public class JDBC4PreparedStatement extends JDBC3PreparedStatement implements java.sql.PreparedStatement {

    /** @param rows rows of the result set of each execution */
    public JDBC4PreparedStatement(int rows) {
        this.rows = rows;
    }

    @Override
    public void setNString(int index, String value) throws SQLException {
        throw new SQLFeatureNotSupportedException();
    }
}
