package org.springframework.cache;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Fake of Spring's {@code Cache} (Framework 6.1+ shape, with the default methods). */
public interface Cache {

    String getName();

    Object getNativeCache();

    ValueWrapper get(Object key);

    <T> T get(Object key, Class<T> type);

    <T> T get(Object key, Callable<T> valueLoader);

    default CompletableFuture<?> retrieve(Object key) {
        throw new UnsupportedOperationException("retrieve");
    }

    default <T> CompletableFuture<T> retrieve(Object key, Supplier<CompletableFuture<T>> valueLoader) {
        throw new UnsupportedOperationException("retrieve");
    }

    void put(Object key, Object value);

    default ValueWrapper putIfAbsent(Object key, Object value) {
        ValueWrapper existing = get(key);
        if (existing == null) {
            put(key, value);
        }
        return existing;
    }

    void evict(Object key);

    default boolean evictIfPresent(Object key) {
        evict(key);
        return false;
    }

    void clear();

    default boolean invalidate() {
        clear();
        return false;
    }

    interface ValueWrapper {

        Object get();
    }
}
