package org.apache.commons.pool2.impl;

import org.apache.commons.pool2.ObjectPool;

/** Fake of commons-pool2's pool: the getters the pool gauges of DBCP2 read. */
public class GenericObjectPool<T> implements ObjectPool<T> {

    public volatile int numActive;
    public volatile int numIdle;
    public volatile int numWaiters;
    /** Handed out by the borrows. */
    public volatile T object;
    /** Thrown by the next borrows when set. */
    public volatile Exception failure;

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
        return 8;
    }

    public int getMaxIdle() {
        return 6;
    }

    public int getMinIdle() {
        return 2;
    }
}
