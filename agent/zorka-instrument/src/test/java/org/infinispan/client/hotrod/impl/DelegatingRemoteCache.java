package org.infinispan.client.hotrod.impl;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Fake of the wrapper of a cache (flags, data format): every method calls the delegate's. */
public class DelegatingRemoteCache<K, V> extends RemoteCacheSupport<K, V> {

    protected final RemoteCacheSupport<K, V> delegate;

    public DelegatingRemoteCache(RemoteCacheSupport<K, V> delegate) {
        this.delegate = delegate;
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public CompletableFuture<V> getAsync(K key) {
        return delegate.getAsync(key);
    }

    @Override
    public CompletableFuture<V> putAsync(K key, V value, long lifespan, TimeUnit unit) {
        return delegate.putAsync(key, value, lifespan, unit);
    }

    @Override
    public CompletableFuture<V> putIfAbsentAsync(K key, V value, long lifespan, TimeUnit unit) {
        return delegate.putIfAbsentAsync(key, value, lifespan, unit);
    }

    @Override
    public CompletableFuture<V> replaceAsync(K key, V value, long lifespan, TimeUnit unit) {
        return delegate.replaceAsync(key, value, lifespan, unit);
    }

    @Override
    public CompletableFuture<Boolean> replaceAsync(K key, V oldValue, V newValue, long lifespan, TimeUnit unit) {
        return delegate.replaceAsync(key, oldValue, newValue, lifespan, unit);
    }

    @Override
    public CompletableFuture<V> removeAsync(Object key) {
        return delegate.removeAsync(key);
    }

    @Override
    public CompletableFuture<Boolean> removeAsync(Object key, Object value) {
        return delegate.removeAsync(key, value);
    }

    @Override
    public CompletableFuture<Boolean> containsKeyAsync(K key) {
        return delegate.containsKeyAsync(key);
    }

    @Override
    public CompletableFuture<Object> getWithMetadataAsync(K key) {
        return delegate.getWithMetadataAsync(key);
    }

    @Override
    public CompletableFuture<Boolean> removeWithVersionAsync(K key, long version) {
        return delegate.removeWithVersionAsync(key, version);
    }

    @Override
    public CompletableFuture<Boolean> replaceWithVersionAsync(K key, V value, long version) {
        return delegate.replaceWithVersionAsync(key, value, version);
    }

    @Override
    public CompletableFuture<V> computeAsync(K key, BiFunction<K, V, V> function) {
        return delegate.computeAsync(key, function);
    }

    @Override
    public CompletableFuture<V> computeIfAbsentAsync(K key, Function<K, V> function) {
        return delegate.computeIfAbsentAsync(key, function);
    }

    @Override
    public CompletableFuture<V> computeIfPresentAsync(K key, BiFunction<K, V, V> function) {
        return delegate.computeIfPresentAsync(key, function);
    }

    @Override
    public CompletableFuture<V> mergeAsync(K key, V value, BiFunction<V, V, V> function) {
        return delegate.mergeAsync(key, value, function);
    }

    @Override
    public CompletableFuture<Void> putAllAsync(Map<K, V> map) {
        return delegate.putAllAsync(map);
    }

    @Override
    public CompletableFuture<Map<K, V>> getAllAsync(Set<K> keys) {
        return delegate.getAllAsync(keys);
    }

    @Override
    public CompletableFuture<Long> sizeAsync() {
        return delegate.sizeAsync();
    }

    @Override
    public CompletableFuture<Void> clearAsync() {
        return delegate.clearAsync();
    }
}
