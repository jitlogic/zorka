package com.zaxxer.hikari;

/** Fake of HikariCP's configuration: the getters the pool gauges and {@code JdbcPoolUnitTest} read. */
public class HikariConfig {

    private String poolName;
    private volatile int maximumPoolSize = 10;
    private volatile int minimumIdle = 1;

    public String getPoolName() {
        return poolName;
    }

    public void setPoolName(String poolName) {
        this.poolName = poolName;
    }

    public int getMaximumPoolSize() {
        return maximumPoolSize;
    }

    public void setMaximumPoolSize(int maximumPoolSize) {
        this.maximumPoolSize = maximumPoolSize;
    }

    public int getMinimumIdle() {
        return minimumIdle;
    }

    public void setMinimumIdle(int minimumIdle) {
        this.minimumIdle = minimumIdle;
    }
}
