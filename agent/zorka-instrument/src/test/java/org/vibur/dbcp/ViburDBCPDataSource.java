package org.vibur.dbcp;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.logging.Logger;

/**
 * Fake of Vibur's data source: {@code start()} creates the pool and, with {@code enableJMX}, the monitoring object;
 * {@code getConnection()} borrows.
 */
public class ViburDBCPDataSource implements DataSource {

    private static int numbers;

    private String name = "p" + (++numbers);
    private boolean enableJmx = true;
    private PoolService pool;
    /** Handed out by the borrows. */
    public volatile Connection connection;
    /** Thrown by the next borrows when set. */
    public volatile Exception failure;

    public void start() {
        pool = new PoolService();
        if (enableJmx) {
            ViburMonitoring.registerMBean(this);
        }
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setEnableJMX(boolean enableJmx) {
        this.enableJmx = enableJmx;
    }

    public PoolService getPool() {
        return pool;
    }

    public int getPoolMaxSize() {
        return 8;
    }

    @Override
    public Connection getConnection() throws SQLException {
        Exception e = failure;
        if (e instanceof SQLException) {
            throw (SQLException) e;
        }
        if (e != null) {
            throw (RuntimeException) e;
        }
        return connection;
    }

    @Override
    public Connection getConnection(String username, String password) {
        throw new UnsupportedOperationException();
    }

    @Override
    public PrintWriter getLogWriter() {
        return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {
    }

    @Override
    public void setLoginTimeout(int seconds) {
    }

    @Override
    public int getLoginTimeout() {
        return 0;
    }

    @Override
    public Logger getParentLogger() {
        return null;
    }

    @Override
    public <T> T unwrap(Class<T> iface) {
        return null;
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) {
        return false;
    }
}
