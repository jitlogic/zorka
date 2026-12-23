package org.springframework.cache.concurrent;

import org.springframework.cache.support.AbstractValueAdaptingCache;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

/** Fake of Spring's {@code ConcurrentMapCache}. */
public class ConcurrentMapCache extends AbstractValueAdaptingCache {

    private final String name;
    private final ConcurrentMap<Object, Object> store = new ConcurrentHashMap<>();

    public ConcurrentMapCache(String name) {
        this.name = name;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Object getNativeCache() {
        return store;
    }

    @Override
    protected Object lookup(Object key) {
        return store.get(key);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(Object key, Callable<T> valueLoader) {
        return (T) fromStoreValue(store.computeIfAbsent(key, k -> {
            try {
                return toStoreValue(valueLoader.call());
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }));
    }

    @Override
    public CompletableFuture<?> retrieve(Object key) {
        Object value = lookup(key);
        return value != null ? CompletableFuture.completedFuture(toValueWrapper(value)) : null;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> CompletableFuture<T> retrieve(Object key, Supplier<CompletableFuture<T>> valueLoader) {
        return CompletableFuture.supplyAsync(() ->
            (T) fromStoreValue(store.computeIfAbsent(key, k -> toStoreValue(valueLoader.get().join()))));
    }

    @Override
    public void put(Object key, Object value) {
        store.put(key, toStoreValue(value));
    }

    @Override
    public ValueWrapper putIfAbsent(Object key, Object value) {
        return toValueWrapper(store.putIfAbsent(key, toStoreValue(value)));
    }

    @Override
    public void evict(Object key) {
        store.remove(key);
    }

    @Override
    public boolean evictIfPresent(Object key) {
        return store.remove(key) != null;
    }

    @Override
    public void clear() {
        store.clear();
    }

    @Override
    public boolean invalidate() {
        boolean notEmpty = !store.isEmpty();
        store.clear();
        return notEmpty;
    }
}
