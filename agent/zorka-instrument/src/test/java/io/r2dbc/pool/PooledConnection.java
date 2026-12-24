package io.r2dbc.pool;

import io.r2dbc.spi.Batch;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Statement;

/** Fake of r2dbc-pool: returns the driver's own statements. */
public class PooledConnection implements Connection {
    private final Connection connection;

    public PooledConnection(Connection connection) {
        this.connection = connection;
    }

    @Override
    public Statement createStatement(String sql) {
        return connection.createStatement(sql);
    }

    @Override
    public Batch createBatch() {
        return connection.createBatch();
    }
}
