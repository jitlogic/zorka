package com.jitlogic.zorka.instrument.db.jdbc.fake;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.pool.HikariPool;
import oracle.ucp.UniversalConnectionPoolStatistics;
import oracle.ucp.jdbc.PoolDataSourceImpl;
import org.apache.commons.dbcp2.PoolingDataSource;
import org.apache.commons.pool2.impl.GenericObjectPool;
import org.apache.tomcat.jdbc.pool.ConnectionPool;
import org.apache.tomcat.jdbc.pool.PoolExhaustedException;
import org.apache.tomcat.jdbc.pool.PoolProperties;
import org.vibur.dbcp.ViburDBCPDataSource;
import org.vibur.dbcp.ViburMonitoring;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientConnectionException;
import java.util.NoSuchElementException;

/**
 * What an application does with its connection pools, loaded by a {@code TransformingLoader} with the fake pool
 * libraries, so that their constructors and borrows run through the Probes. Takes and returns JDK types only.
 */
public final class PoolScenarios {

    private PoolScenarios() {
    }

    /** A Hikari pool: max 10, idle min 1. */
    public static Object hikari(String name, int active, int idle, int waiting) {
        HikariConfig config = new HikariConfig();
        config.setPoolName(name);
        HikariPool pool = new HikariPool(config);
        pool.active = active;
        pool.idle = idle;
        pool.waiting = waiting;
        return pool;
    }

    /** A DBCP2 data source over its pool: max total 8, idle 2 to 6. */
    public static Object dbcp2(int active, int idle, int waiting) {
        GenericObjectPool<Connection> pool = new GenericObjectPool<Connection>();
        pool.numActive = active;
        pool.numIdle = idle;
        pool.numWaiters = waiting;
        return new PoolingDataSource<Connection>(pool);
    }

    /** A further data source over the pool of another. */
    @SuppressWarnings("unchecked")
    public static Object dbcp2Over(Object dataSource) {
        return new PoolingDataSource<Connection>(((PoolingDataSource<Connection>) dataSource).fakePool());
    }

    /** A Tomcat JDBC pool: max active 20, idle 3 to 7; a null name leaves Tomcat's default. */
    public static Object tomcat(String name, int active, int idle, int waiting) throws SQLException {
        PoolProperties properties = new PoolProperties();
        if (name != null) {
            properties.setName(name);
        }
        ConnectionPool pool = new ConnectionPool(properties);
        pool.active = active;
        pool.idle = idle;
        pool.waitCount = waiting;
        return pool;
    }

    /** A started Vibur data source: max size 8; a null name leaves Vibur's default. */
    public static Object vibur(String name, boolean jmx, int taken, int remaining, int waiting) {
        ViburDBCPDataSource ds = new ViburDBCPDataSource();
        if (name != null) {
            ds.setName(name);
        }
        ds.setEnableJMX(jmx);
        ds.start();
        ViburMonitoring monitoring = ViburMonitoring.of(ds);
        if (monitoring != null) {
            monitoring.taken = taken;
            monitoring.remainingCreated = remaining;
        }
        ds.getPool().fakeSemaphore().queueLength = waiting;
        return ds;
    }

    /** A Vibur data source that the application has not started yet. */
    public static Object viburUnstarted(String name) {
        ViburDBCPDataSource ds = new ViburDBCPDataSource();
        ds.setName(name);
        return ds;
    }

    public static void viburStart(Object dataSource) {
        ((ViburDBCPDataSource) dataSource).start();
    }

    /** A UCP data source; its pool is made by the first borrow or by {@code startPool}. */
    public static Object ucp(String name, int borrowed, int available) {
        PoolDataSourceImpl ds = new PoolDataSourceImpl();
        ds.setConnectionPoolName(name);
        ds.borrowed = borrowed;
        ds.available = available;
        return ds;
    }

    public static void startPool(Object dataSource) throws SQLException {
        ((PoolDataSourceImpl) dataSource).startPool();
    }

    /** What the statistics of a started UCP pool read from now on. */
    public static void statistics(Object dataSource, int pending, long borrowed, long waitMillis, int failed) {
        UniversalConnectionPoolStatistics s = ((PoolDataSourceImpl) dataSource).getStatistics();
        s.pendingRequestsCount = pending;
        s.cumulativeConnectionBorrowedCount = borrowed;
        s.cumulativeConnectionWaitTime = waitMillis;
        s.cumulativeFailedConnectionWaitCount = failed;
    }

    public static void breakStatistics(Object dataSource) {
        ((PoolDataSourceImpl) dataSource).getStatistics().broken = true;
    }

    public static void unreachable(Object dataSource) {
        ((PoolDataSourceImpl) dataSource).unreachable = true;
    }

    /** A further monitoring object of a data source, as after its MBean was taken out. */
    public static void viburMonitorAgain(Object dataSource) {
        ViburMonitoring.registerMBean((ViburDBCPDataSource) dataSource);
    }

    /** Sets what the borrows of a pool hand out. */
    @SuppressWarnings("unchecked")
    public static void handOut(Object pool, Connection connection) {
        if (pool instanceof HikariPool) {
            ((HikariPool) pool).connection = connection;
        } else if (pool instanceof PoolingDataSource) {
            ((GenericObjectPool<Connection>) ((PoolingDataSource<Connection>) pool).fakePool()).object = connection;
        } else if (pool instanceof ConnectionPool) {
            ((ConnectionPool) pool).connection = connection;
        } else if (pool instanceof PoolDataSourceImpl) {
            ((PoolDataSourceImpl) pool).connection = connection;
        } else {
            ((ViburDBCPDataSource) pool).connection = connection;
        }
    }

    /** @return the connection the pool handed out */
    public static Connection borrow(Object pool) throws SQLException {
        if (pool instanceof HikariPool) {
            return ((HikariPool) pool).getConnection(30000);
        }
        if (pool instanceof PoolingDataSource) {
            return ((PoolingDataSource<?>) pool).getConnection();
        }
        if (pool instanceof ConnectionPool) {
            return ((ConnectionPool) pool).getConnection();
        }
        if (pool instanceof PoolDataSourceImpl) {
            return ((PoolDataSourceImpl) pool).getConnection();
        }
        return ((ViburDBCPDataSource) pool).getConnection();
    }

    /** Tomcat's other borrow method. */
    public static Connection borrowAs(Object pool, String user) throws SQLException {
        return ((ConnectionPool) pool).getConnection(user, "secret");
    }

    /** Makes the next borrows of a pool throw (for DBCP2: makes its pool throw). */
    @SuppressWarnings("unchecked")
    public static void fail(Object pool, Exception failure) {
        if (pool instanceof HikariPool) {
            ((HikariPool) pool).failure = failure;
        } else if (pool instanceof PoolingDataSource) {
            ((GenericObjectPool<Connection>) ((PoolingDataSource<Connection>) pool).fakePool()).failure = failure;
        } else if (pool instanceof ConnectionPool) {
            ((ConnectionPool) pool).failure = failure;
        } else {
            ((ViburDBCPDataSource) pool).failure = failure;
        }
    }

    /** Makes the next borrows of a pool give up waiting, each library in its own way. */
    public static void exhaust(Object pool) {
        if (pool instanceof HikariPool) {
            fail(pool, new SQLTransientConnectionException("Connection is not available"));
        } else if (pool instanceof PoolingDataSource) {
            fail(pool, new NoSuchElementException("Timeout waiting for idle object"));
        } else if (pool instanceof ConnectionPool) {
            fail(pool, new PoolExhaustedException("Unable to fetch a connection"));
        } else {
            fail(pool, new SQLTimeoutException("Pool " + pool + " is exhausted"));
        }
    }
}
