package org.springframework.cache.transaction;

import org.springframework.cache.Cache;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Fake of Spring's decorator: in a "transaction" (a list the test runs) writes are deferred to after commit. */
public class TransactionAwareCacheDecorator implements Cache {

    private final Cache targetCache;
    private final List<Runnable> afterCommit;

    public TransactionAwareCacheDecorator(Cache targetCache, List<Runnable> afterCommit) {
        this.targetCache = targetCache;
        this.afterCommit = afterCommit;
    }

    private void later(Runnable write) {
        if (afterCommit != null) {
            afterCommit.add(write);
        } else {
            write.run();
        }
    }

    @Override
    public String getName() {
        return targetCache.getName();
    }

    @Override
    public Object getNativeCache() {
        return targetCache.getNativeCache();
    }

    @Override
    public ValueWrapper get(Object key) {
        return targetCache.get(key);
    }

    @Override
    public <T> T get(Object key, Class<T> type) {
        return targetCache.get(key, type);
    }

    @Override
    public <T> T get(Object key, Callable<T> valueLoader) {
        return targetCache.get(key, valueLoader);
    }

    @Override
    public CompletableFuture<?> retrieve(Object key) {
        return targetCache.retrieve(key);
    }

    @Override
    public <T> CompletableFuture<T> retrieve(Object key, Supplier<CompletableFuture<T>> valueLoader) {
        return targetCache.retrieve(key, valueLoader);
    }

    @Override
    public void put(Object key, Object value) {
        later(() -> targetCache.put(key, value));
    }

    @Override
    public ValueWrapper putIfAbsent(Object key, Object value) {
        return targetCache.putIfAbsent(key, value);
    }

    @Override
    public void evict(Object key) {
        later(() -> targetCache.evict(key));
    }

    @Override
    public boolean evictIfPresent(Object key) {
        return targetCache.evictIfPresent(key);
    }

    @Override
    public void clear() {
        later(targetCache::clear);
    }

    @Override
    public boolean invalidate() {
        return targetCache.invalidate();
    }
}
