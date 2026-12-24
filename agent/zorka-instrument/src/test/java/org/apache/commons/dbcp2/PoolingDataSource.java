package org.apache.commons.dbcp2;

import org.apache.commons.pool2.ObjectPool;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.NoSuchElementException;
import java.util.logging.Logger;

/**
 * Fake of DBCP2's data source over a pool: the constructor, the field {@code pool} and {@code getConnection()} with
 * the real one's wrapping of what the pool throws.
 */
public class PoolingDataSource<C extends Connection> implements DataSource {

    private final ObjectPool<C> pool;

    public PoolingDataSource(ObjectPool<C> pool) {
        this.pool = pool;
    }

    /** Only of the fake: the pool behind. */
    public ObjectPool<C> fakePool() {
        return pool;
    }

    @Override
    public Connection getConnection() throws SQLException {
        try {
            return pool.borrowObject();
        } catch (NoSuchElementException e) {
            throw new SQLException("Cannot get a connection, pool error " + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new SQLException("Cannot get a connection, general error", e);
        }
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
