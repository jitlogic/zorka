package com.example.redisapp;

import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

/** Jedis pools. */
public final class PoolScenarios {

    private PoolScenarios() {
    }

    /** A pool registered in JMX under {@code jmxName}, or not at all when it is null. */
    public static Object pool(int maxTotal, String jmxName) {
        return new JedisPool(maxTotal, jmxName);
    }

    /** As {@link #pool} without JMX, through the constructor that chains to another. */
    public static Object chained(int maxTotal) {
        return new JedisPool(maxTotal);
    }

    public static void borrow(Object pool) {
        ((JedisPool) pool).getResource();
    }

    public static void giveBack(Object pool) {
        ((JedisPool) pool).returnObject((Jedis) null);
    }

    public static void breakFactory(Object pool, Exception failure) {
        ((JedisPool) pool).failure = failure;
    }
}
