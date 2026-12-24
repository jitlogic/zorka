package org.apache.tomcat.jdbc.pool;

import java.sql.SQLException;

/** Fake of Tomcat JDBC's timeout signal. */
public class PoolExhaustedException extends SQLException {

    public PoolExhaustedException(String message) {
        super(message);
    }
}
