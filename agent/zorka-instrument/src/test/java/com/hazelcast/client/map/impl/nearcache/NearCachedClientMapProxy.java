package com.hazelcast.client.map.impl.nearcache;

import com.hazelcast.client.impl.proxy.ClientMapProxy;
import com.hazelcast.spi.impl.InternalCompletableFuture;

import java.util.HashMap;
import java.util.Map;

/** Fake of the near-cache subclass: {@code get} and {@code getAsync} answer a hit without a request. */
public class NearCachedClientMapProxy<K, V> extends ClientMapProxy<K, V> {

    private final Map<Object, Object> near = new HashMap<Object, Object>();

    public NearCachedClientMapProxy(String name) {
        super(name);
    }

    @Override
    public V get(Object key) {
        Object hit = near.get(key);
        return hit != null ? (V) hit : super.get(key);
    }

    @Override
    public InternalCompletableFuture<V> getAsync(K key) {
        Object hit = near.get(key);
        if (hit != null) {
            InternalCompletableFuture<V> f = new InternalCompletableFuture<V>();
            f.complete((V) hit);
            return f;
        }
        return super.getAsync(key);
    }

    /** Puts an entry into the near cache. */
    public void remember(K key, V value) {
        near.put(key, value);
    }
}
