package org.apache.commons.pool2.impl;

import org.apache.commons.pool2.ObjectPool;

import javax.management.MalformedObjectNameException;
import javax.management.ObjectName;

/** Fake of commons-pool2's pool: the getters the pool gauges of DBCP2 and Jedis read. */
public class GenericObjectPool<T> implements ObjectPool<T> {

    public volatile int numActive;
    public volatile int numIdle;
    public volatile int numWaiters;
    /** Handed out by the borrows. */
    public volatile T object;
    /** Thrown by the next borrows when set. */
    public volatile Exception failure;

    private final int maxTotal;
    private final ObjectName jmxName;

    public GenericObjectPool() {
        this(8, null);
    }

    /** A pool registered in JMX under {@code jmxName}, or not at all when it is null. */
    public GenericObjectPool(int maxTotal, String jmxName) {
        this.maxTotal = maxTotal;
        try {
            this.jmxName = jmxName != null
                ? new ObjectName("org.apache.commons.pool2:type=GenericObjectPool,name=" + jmxName) : null;
        } catch (MalformedObjectNameException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public final ObjectName getJmxName() {
        return jmxName;
    }

    @Override
    public T borrowObject() throws Exception {
        Exception e = failure;
        if (e != null) {
            throw e;
        }
        return object;
    }

    public int getNumActive() {
        return numActive;
    }

    public int getNumIdle() {
        return numIdle;
    }

    public int getNumWaiters() {
        return numWaiters;
    }

    public int getMaxTotal() {
        return maxTotal;
    }

    public int getMaxIdle() {
        return 6;
    }

    public int getMinIdle() {
        return 2;
    }
}
