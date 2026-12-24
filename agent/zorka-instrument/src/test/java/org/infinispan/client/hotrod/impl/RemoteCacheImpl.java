package org.infinispan.client.hotrod.impl;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Fake of the cache that talks to the server. The conditional and compute operations read first and write in a
 * {@code thenCompose} lambda of this class, on the thread of the response, as the real one.
 */
public class RemoteCacheImpl<K, V> extends RemoteCacheSupport<K, V> {

    private final String name;
    private final Transport transport;
    private final Map<Object, Object> data = new HashMap<Object, Object>();

    public RemoteCacheImpl(String name, Transport transport) {
        this.name = name;
        this.transport = transport;
    }

    @Override
    public String getName() {
        return name;
    }

    private <T> CompletableFuture<T> send(Object key, Object value, Object answer) {
        if (Server.refuse != null) {
            throw Server.refuse;
        }
        return (CompletableFuture<T>) (CompletableFuture<?>) transport.send(key, value, answer);
    }

    @Override
    public CompletableFuture<V> getAsync(Object key) {
        return send(key, null, data.get(key));
    }

    @Override
    public CompletableFuture<V> putAsync(K key, V value, long lifespan, TimeUnit unit) {
        return send(key, value, data.put(key, value));
    }

    @Override
    public CompletableFuture<V> putIfAbsentAsync(K key, V value, long lifespan, TimeUnit unit) {
        return send(key, value, data.putIfAbsent(key, value));
    }

    @Override
    public CompletableFuture<V> replaceAsync(K key, V value, long lifespan, TimeUnit unit) {
        return send(key, value, data.replace(key, value));
    }

    @Override
    public CompletableFuture<V> removeAsync(Object key) {
        return send(key, null, data.remove(key));
    }

    @Override
    public CompletableFuture<Boolean> containsKeyAsync(K key) {
        return send(key, null, data.containsKey(key));
    }

    @Override
    public CompletableFuture<Object> getWithMetadataAsync(K key) {
        return send(key, null, data.get(key));
    }

    @Override
    public CompletableFuture<Boolean> removeWithVersionAsync(K key, long version) {
        if (Server.conflicts > 0) {
            Server.conflicts--;
            return send(key, null, false);
        }
        return send(key, null, data.remove(key) != null);
    }

    @Override
    public CompletableFuture<Boolean> replaceWithVersionAsync(K key, V value, long version) {
        if (Server.conflicts > 0) {
            Server.conflicts--;
            return send(key, value, false);
        }
        return send(key, value, data.replace(key, value) != null);
    }

    @Override
    public CompletableFuture<Boolean> replaceAsync(K key, V oldValue, V newValue, long lifespan, TimeUnit unit) {
        return getWithMetadataAsync(key).thenCompose(current -> {
            if (!Objects.equals(current, oldValue)) {
                return CompletableFuture.completedFuture(false);
            }
            return replaceWithVersionAsync(key, newValue, 1).thenCompose(written -> written
                ? CompletableFuture.completedFuture(true) : replaceAsync(key, oldValue, newValue, lifespan, unit));
        });
    }

    @Override
    public CompletableFuture<Boolean> removeAsync(Object key, Object value) {
        return getWithMetadataAsync((K) key).thenCompose(current -> Objects.equals(current, value)
            ? removeWithVersionAsync((K) key, 1) : CompletableFuture.completedFuture(false));
    }

    @Override
    public CompletableFuture<V> computeAsync(K key, BiFunction<K, V, V> function) {
        return getWithMetadataAsync(key).thenCompose(current -> {
            V value = function.apply(key, (V) current);
            return current == null ? putIfAbsentAsync(key, value).thenApply(x -> value)
                : replaceWithVersionAsync(key, value, 1).thenApply(x -> value);
        });
    }

    @Override
    public CompletableFuture<V> computeIfAbsentAsync(K key, Function<K, V> function) {
        return getAsync(key).thenCompose(current -> {
            if (current != null) {
                return CompletableFuture.completedFuture(current);
            }
            V value = function.apply(key);
            return putIfAbsentAsync(key, value).thenApply(x -> value);
        });
    }

    @Override
    public CompletableFuture<V> computeIfPresentAsync(K key, BiFunction<K, V, V> function) {
        return getWithMetadataAsync(key).thenCompose(current -> {
            if (current == null) {
                return CompletableFuture.completedFuture(null);
            }
            V value = function.apply(key, (V) current);
            return replaceWithVersionAsync(key, value, 1).thenApply(x -> value);
        });
    }

    @Override
    public CompletableFuture<V> mergeAsync(K key, V value, BiFunction<V, V, V> function) {
        throw new UnsupportedOperationException("merge");
    }

    @Override
    public CompletableFuture<Void> putAllAsync(Map<K, V> map) {
        data.putAll(map);
        return send(null, null, null);
    }

    @Override
    public CompletableFuture<Map<K, V>> getAllAsync(Set<K> keys) {
        return send(null, null, new HashMap<Object, Object>(data));
    }

    @Override
    public CompletableFuture<Long> sizeAsync() {
        return send(null, null, (long) data.size());
    }

    @Override
    public CompletableFuture<Void> clearAsync() {
        data.clear();
        return send(null, null, null);
    }

    /** Stores an entry without a request. */
    public void seed(K key, V value) {
        data.put(key, value);
    }
}
