package org.apache.tomcat.jdbc.pool;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Fake of Tomcat JDBC's pool: the constructor, the borrow methods and the getters. Unlike the real one,
 * {@code getConnection()} goes through the other overload, so that a nested borrow is covered.
 */
public class ConnectionPool {

    private final PoolConfiguration properties;
    public volatile int active;
    public volatile int idle;
    public volatile int waitCount;
    /** Handed out by the borrows. */
    public volatile Connection connection;
    /** Thrown by the next borrows when set. */
    public volatile Exception failure;

    public ConnectionPool(PoolConfiguration properties) throws SQLException {
        this.properties = properties;
    }

    public Connection getConnection() throws SQLException {
        return getConnection(null, null);
    }

    public Connection getConnection(String username, String password) throws SQLException {
        Exception e = failure;
        if (e instanceof SQLException) {
            throw (SQLException) e;
        }
        if (e != null) {
            throw (RuntimeException) e;
        }
        return connection;
    }

    public String getName() {
        return properties.getName();
    }

    public PoolConfiguration getPoolProperties() {
        return properties;
    }

    public int getActive() {
        return active;
    }

    public int getIdle() {
        return idle;
    }

    public int getWaitCount() {
        return waitCount;
    }
}
