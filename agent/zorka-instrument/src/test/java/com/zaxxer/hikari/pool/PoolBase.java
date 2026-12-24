package com.zaxxer.hikari.pool;

import com.zaxxer.hikari.HikariConfig;

/** Fake of the superclass of {@code HikariPool}, which declares the pool's name and configuration. */
abstract class PoolBase {

    private static int numbers;

    public final HikariConfig config;
    protected final String poolName;

    PoolBase(HikariConfig config) {
        this.config = config;
        this.poolName = config.getPoolName() != null ? config.getPoolName() : "HikariPool-" + (++numbers);
    }
}
