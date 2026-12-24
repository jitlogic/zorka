package com.mongodb.internal.connection;

/** Test stub named as the driver's pool of items: only its counts. */
public class ConcurrentPool<T> {

    private volatile int inUse;
    private volatile int available;

    public void set(int inUse, int available) {
        this.inUse = inUse;
        this.available = available;
    }

    public int getInUseCount() {
        return inUse;
    }

    public int getAvailableCount() {
        return available;
    }
}
