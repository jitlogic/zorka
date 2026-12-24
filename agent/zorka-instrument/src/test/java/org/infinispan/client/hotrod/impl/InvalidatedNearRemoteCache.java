package org.infinispan.client.hotrod.impl;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Fake of the near cache: {@code getAsync} answers a hit itself, else reads through {@code getWithMetadataAsync}. */
public class InvalidatedNearRemoteCache<K, V> extends DelegatingRemoteCache<K, V> {

    private final Map<Object, Object> near = new HashMap<Object, Object>();

    public InvalidatedNearRemoteCache(RemoteCacheSupport<K, V> delegate) {
        super(delegate);
    }

    @Override
    public CompletableFuture<V> getAsync(Object key) {
        Object hit = near.get(key);
        return hit != null ? CompletableFuture.completedFuture((V) hit)
            : (CompletableFuture<V>) (CompletableFuture<?>) delegate.getWithMetadataAsync((K) key);
    }

    /** Puts an entry into the near cache. */
    public void remember(K key, V value) {
        near.put(key, value);
    }
}
