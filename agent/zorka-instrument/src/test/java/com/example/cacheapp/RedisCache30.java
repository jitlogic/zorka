package com.example.cacheapp;

import org.springframework.cache.support.AbstractValueAdaptingCache;

import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

/** The shape of spring-data-redis 3.0's {@code RedisCache}: a loader miss stores through its own {@code put}. */
public class RedisCache30 extends AbstractValueAdaptingCache {

    private final String name;
    final Map<Object, Object> store = new ConcurrentHashMap<>();

    public RedisCache30(String name) {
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
        ValueWrapper result = get(key);
        if (result != null) {
            return (T) result.get();
        }
        T value;
        try {
            value = valueLoader.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        put(key, value);
        return value;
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
    public void clear() {
        clear("*");
    }

    /** Not part of {@code Cache}. */
    public void clear(String pattern) {
        store.clear();
    }
}
