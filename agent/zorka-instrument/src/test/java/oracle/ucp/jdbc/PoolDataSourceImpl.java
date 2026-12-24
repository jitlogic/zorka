package oracle.ucp.jdbc;

import oracle.ucp.UniversalConnectionPoolStatistics;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Fake of UCP's data source with the real one's ways to the pool: the public {@code startPool} overloads, the
 * protected {@code startPool} that every borrow runs, and {@code createPoolWithDefaultProperties}, run once when the
 * pool is made.
 */
public class PoolDataSourceImpl {

    private String connectionPoolName;
    private volatile UniversalConnectionPoolStatistics statistics;
    public volatile int borrowed;
    public volatile int available;
    /** Handed out by the borrows. */
    public volatile Connection connection;
    /** Makes the pool fail to be made. */
    public volatile boolean unreachable;

    public void startPool() throws SQLException {
        startPool("default");
    }

    public void startPool(String connectionRetrievalInfo) throws SQLException {
        startPool(false);
    }

    protected void startPool(boolean implicit) throws SQLException {
        if (statistics == null) {
            createPoolWithDefaultProperties();
        }
    }

    protected void createPoolWithDefaultProperties() throws SQLException {
        if (unreachable) {
            throw new SQLException("UCP-29: failed to start the pool");
        }
        statistics = new UniversalConnectionPoolStatistics();
    }

    public Connection getConnection() throws SQLException {
        startPool(true);
        return connection;
    }

    public String getConnectionPoolName() {
        return connectionPoolName;
    }

    public void setConnectionPoolName(String connectionPoolName) {
        this.connectionPoolName = connectionPoolName;
    }

    public int getMaxPoolSize() {
        return 8;
    }

    public int getBorrowedConnectionsCount() {
        return borrowed;
    }

    public int getAvailableConnectionsCount() {
        return available;
    }

    public UniversalConnectionPoolStatistics getStatistics() {
        return statistics;
    }
}
