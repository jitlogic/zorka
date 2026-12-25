package org.sqlite.jdbc4;

import org.sqlite.jdbc3.JDBC3ResultSet;

import java.sql.SQLException;

/** As sqlite-jdbc's class of this name: it names the interface and declares {@code close}. */
public class JDBC4ResultSet extends JDBC3ResultSet implements java.sql.ResultSet {

    @Override
    public void close() throws SQLException {
        left = 0;
    }
}
