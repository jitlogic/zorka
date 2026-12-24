package com.zaxxer.hikari.pool;

import com.zaxxer.hikari.HikariConfig;

import java.sql.Connection;
import java.sql.SQLException;

/** Fake of HikariCP's pool: the constructor, the borrow method and the getters of {@code HikariPoolMXBean}. */
public final class HikariPool extends PoolBase {

    public volatile int active;
    public volatile int idle;
    public volatile int waiting;
    /** Handed out by the borrows. */
    public volatile Connection connection;
    /** Thrown by the next borrows when set. */
    public volatile Exception failure;

    public HikariPool(HikariConfig config) {
        super(config);
    }

    public Connection getConnection(long hardTimeout) throws SQLException {
        Exception e = failure;
        if (e instanceof SQLException) {
            throw (SQLException) e;
        }
        if (e != null) {
            throw (RuntimeException) e;
        }
        return connection;
    }

    public int getActiveConnections() {
        return active;
    }

    public int getIdleConnections() {
        return idle;
    }

    public int getThreadsAwaitingConnection() {
        return waiting;
    }
}
