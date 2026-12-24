package com.hazelcast.client.impl.proxy;

import com.hazelcast.client.impl.spi.impl.ClientInvocation;
import com.hazelcast.client.impl.spi.impl.Cluster;
import com.hazelcast.map.IMap;
import com.hazelcast.spi.impl.InternalCompletableFuture;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Fake of the client's map proxy, shaped like 5.1.7 to 5.7.0: overloads of the sync methods call each other, the
 * async methods return {@code InternalCompletableFuture} and send one {@link ClientInvocation} each.
 */
public class ClientMapProxy<K, V> implements IMap<K, V> {

    private final String name;
    protected final Map<Object, Object> data = new HashMap<Object, Object>();
    /** Thrown by the next sync operation. */
    public RuntimeException failure;
    /** Sends a request of another object first, as the first async call of a client does. */
    public boolean partitionLookup;

    public ClientMapProxy(String name) {
        this.name = name;
    }

    public String getName() {
        if (name == null) {
            throw new IllegalStateException("destroyed");
        }
        return name;
    }

    private void check() {
        if (failure != null) {
            throw failure;
        }
    }

    public V get(Object key) {
        check();
        return (V) await(data.get(key));
    }

    public V put(K key, V value) {
        return put(key, value, -1, TimeUnit.MILLISECONDS);
    }

    public V put(K key, V value, long ttl, TimeUnit unit) {
        check();
        return (V) data.put(key, value);
    }

    public void set(K key, V value) {
        set(key, value, -1, TimeUnit.MILLISECONDS);
    }

    public void set(K key, V value, long ttl, TimeUnit unit) {
        check();
        data.put(key, value);
    }

    public V remove(Object key) {
        check();
        return (V) data.remove(key);
    }

    public void delete(Object key) {
        check();
        data.remove(key);
    }

    public boolean containsKey(Object key) {
        check();
        return data.containsKey(key);
    }

    public V putIfAbsent(K key, V value) {
        check();
        return (V) data.putIfAbsent(key, value);
    }

    public V replace(K key, V value) {
        check();
        return (V) data.replace(key, value);
    }

    public boolean tryPut(K key, V value, long timeout, TimeUnit unit) {
        check();
        data.put(key, value);
        return true;
    }

    public void putTransient(K key, V value, long ttl, TimeUnit unit) {
        check();
        data.put(key, value);
    }

    public boolean evict(K key) {
        check();
        return data.remove(key) != null;
    }

    public void evictAll() {
        check();
    }

    public void clear() {
        check();
        data.clear();
    }

    public int size() {
        check();
        return data.size();
    }

    public Map<K, V> getAll(Set<K> keys) {
        check();
        Map<K, V> ret = new HashMap<K, V>();
        for (K k : keys) {
            ret.put(k, (V) data.get(k));
        }
        return ret;
    }

    public void putAll(Map<? extends K, ? extends V> map) {
        check();
        data.putAll(map);
    }

    public Set<K> keySet() {
        check();
        return (Set<K>) new LinkedHashSet<Object>(data.keySet());
    }

    public Collection<V> values() {
        check();
        return (Collection<V>) new ArrayList<Object>(data.values());
    }

    public Set<Map.Entry<K, V>> entrySet() {
        check();
        return (Set) new LinkedHashSet<Map.Entry<Object, Object>>(data.entrySet());
    }

    public <R> R executeOnKey(K key, Object processor) {
        check();
        return (R) processor;
    }

    public <R> Map<K, R> executeOnKeys(Set<K> keys, Object processor) {
        check();
        return new HashMap<K, R>();
    }

    public <R> Map<K, R> executeOnEntries(Object processor) {
        check();
        return new HashMap<K, R>();
    }

    private InternalCompletableFuture<Object> send(Object answer) {
        if (partitionLookup) {
            new ClientInvocation("hz:impl:partitionService", null).invoke();
        }
        return new ClientInvocation(name, answer).invoke();
    }

    @Override
    public InternalCompletableFuture<V> getAsync(K key) {
        return (InternalCompletableFuture<V>) (InternalCompletableFuture<?>) send(data.get(key));
    }

    @Override
    public InternalCompletableFuture<V> putAsync(K key, V value) {
        return putAsync(key, value, -1, TimeUnit.MILLISECONDS);
    }

    public InternalCompletableFuture<V> putAsync(K key, V value, long ttl, TimeUnit unit) {
        return (InternalCompletableFuture<V>) (InternalCompletableFuture<?>) send(data.put(key, value));
    }

    public InternalCompletableFuture<Void> setAsync(K key, V value) {
        data.put(key, value);
        return (InternalCompletableFuture<Void>) (InternalCompletableFuture<?>) send(null);
    }

    public InternalCompletableFuture<V> removeAsync(K key) {
        return (InternalCompletableFuture<V>) (InternalCompletableFuture<?>) send(data.remove(key));
    }

    public InternalCompletableFuture<Boolean> deleteAsync(K key) {
        return (InternalCompletableFuture<Boolean>) (InternalCompletableFuture<?>) send(data.remove(key) != null);
    }

    public <R> InternalCompletableFuture<R> submitToKey(K key, Object processor) {
        return (InternalCompletableFuture<R>) (InternalCompletableFuture<?>) send(processor);
    }

    /** A bulk async method: not traced. */
    public InternalCompletableFuture<Void> putAllAsync(Map<? extends K, ? extends V> map) {
        data.putAll(map);
        return (InternalCompletableFuture<Void>) (InternalCompletableFuture<?>) send(null);
    }

    /** What a sync method of the real client does: a request, and the wait for its answer. */
    protected Object await(Object answer) {
        InternalCompletableFuture<Object> f = send(answer);
        Cluster.answer();
        return f.join();
    }
}
