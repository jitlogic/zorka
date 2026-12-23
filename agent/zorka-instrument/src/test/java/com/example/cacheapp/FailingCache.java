package com.example.cacheapp;

/** A cache that is down: its {@code get}, {@code put}, {@code evict} and {@code clear} throw the given exception. */
public class FailingCache extends PlainCache {

    private final RuntimeException failure;

    public FailingCache(String name, RuntimeException failure) {
        super(name);
        this.failure = failure;
    }

    @Override
    public ValueWrapper get(Object key) {
        throw failure;
    }

    @Override
    public void put(Object key, Object value) {
        throw failure;
    }

    @Override
    public void evict(Object key) {
        throw failure;
    }

    @Override
    public void clear() {
        throw failure;
    }
}
