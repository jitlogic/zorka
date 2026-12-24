package com.hazelcast.map;

import java.util.concurrent.CompletionStage;

/** Fake of the async half of {@code IMap}: its covariant implementations get compiler bridges, as the real ones. */
public interface IMap<K, V> {

    CompletionStage<V> getAsync(K key);

    CompletionStage<V> putAsync(K key, V value);
}
