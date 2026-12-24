package org.infinispan.client.hotrod.impl;

import org.infinispan.client.hotrod.exceptions.TransportException;

import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Fake of the base of the Hot Rod caches: the short async overloads call the long ones, and every sync method waits
 * for its async form, as in 14.0 to 16.3.
 */
public abstract class RemoteCacheSupport<K, V> {

    public abstract String getName();

    private static <T> T await(CompletableFuture<T> future) {
        Server.answerUntilDone(future);
        try {
            return future.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof SocketTimeoutException) {
                throw new TransportException(e.getCause());
            }
            if (e.getCause() instanceof RuntimeException) {
                throw (RuntimeException) e.getCause();
            }
            throw e;
        }
    }

    public abstract CompletableFuture<V> getAsync(K key);

    public final CompletableFuture<V> putAsync(K key, V value) {
        return putAsync(key, value, -1, TimeUnit.MILLISECONDS);
    }

    public abstract CompletableFuture<V> putAsync(K key, V value, long lifespan, TimeUnit unit);

    public final CompletableFuture<V> putIfAbsentAsync(K key, V value) {
        return putIfAbsentAsync(key, value, -1, TimeUnit.MILLISECONDS);
    }

    public abstract CompletableFuture<V> putIfAbsentAsync(K key, V value, long lifespan, TimeUnit unit);

    public final CompletableFuture<V> replaceAsync(K key, V value) {
        return replaceAsync(key, value, -1L, TimeUnit.MILLISECONDS);
    }

    public abstract CompletableFuture<V> replaceAsync(K key, V value, long lifespan, TimeUnit unit);

    public final CompletableFuture<Boolean> replaceAsync(K key, V oldValue, V newValue) {
        return replaceAsync(key, oldValue, newValue, -1, TimeUnit.MILLISECONDS);
    }

    public abstract CompletableFuture<Boolean> replaceAsync(K key, V oldValue, V newValue, long lifespan,
                                                            TimeUnit unit);

    public abstract CompletableFuture<V> removeAsync(Object key);

    public abstract CompletableFuture<Boolean> removeAsync(Object key, Object value);

    public abstract CompletableFuture<Boolean> containsKeyAsync(K key);

    public abstract CompletableFuture<Object> getWithMetadataAsync(K key);

    public abstract CompletableFuture<Boolean> removeWithVersionAsync(K key, long version);

    public abstract CompletableFuture<Boolean> replaceWithVersionAsync(K key, V value, long version);

    public abstract CompletableFuture<V> computeAsync(K key, BiFunction<K, V, V> function);

    public abstract CompletableFuture<V> computeIfAbsentAsync(K key, Function<K, V> function);

    public abstract CompletableFuture<V> computeIfPresentAsync(K key, BiFunction<K, V, V> function);

    public abstract CompletableFuture<V> mergeAsync(K key, V value, BiFunction<V, V, V> function);

    public abstract CompletableFuture<Void> putAllAsync(Map<K, V> map);

    public abstract CompletableFuture<Map<K, V>> getAllAsync(Set<K> keys);

    public abstract CompletableFuture<Long> sizeAsync();

    public abstract CompletableFuture<Void> clearAsync();

    public final V get(Object key) {
        return await(getAsync((K) key));
    }

    public final V put(K key, V value) {
        return put(key, value, -1, TimeUnit.MILLISECONDS);
    }

    public final V put(K key, V value, long lifespan, TimeUnit unit) {
        return await(putAsync(key, value, lifespan, unit));
    }

    public final V putIfAbsent(K key, V value) {
        return await(putIfAbsentAsync(key, value));
    }

    public final V replace(K key, V value) {
        return await(replaceAsync(key, value));
    }

    public final boolean replace(K key, V oldValue, V newValue) {
        return await(replaceAsync(key, oldValue, newValue));
    }

    public final V remove(Object key) {
        return await(removeAsync(key));
    }

    public final boolean remove(Object key, Object value) {
        return await(removeAsync(key, value));
    }

    public final boolean containsKey(Object key) {
        return await(containsKeyAsync((K) key));
    }

    public final Object getWithMetadata(K key) {
        return await(getWithMetadataAsync(key));
    }

    public final boolean replaceWithVersion(K key, V value, long version) {
        return await(replaceWithVersionAsync(key, value, version));
    }

    public final boolean removeWithVersion(K key, long version) {
        return await(removeWithVersionAsync(key, version));
    }

    public final V compute(K key, BiFunction<K, V, V> function) {
        return await(computeAsync(key, function));
    }

    public final V computeIfAbsent(K key, Function<K, V> function) {
        return await(computeIfAbsentAsync(key, function));
    }

    public final V computeIfPresent(K key, BiFunction<K, V, V> function) {
        return await(computeIfPresentAsync(key, function));
    }

    public final V merge(K key, V value, BiFunction<V, V, V> function) {
        return await(mergeAsync(key, value, function));
    }

    public final void putAll(Map<K, V> map) {
        await(putAllAsync(map));
    }

    public final Map<K, V> getAll(Set<K> keys) {
        return await(getAllAsync(keys));
    }

    public final int size() {
        return (int) (long) await(sizeAsync());
    }

    public final void clear() {
        await(clearAsync());
    }
}
