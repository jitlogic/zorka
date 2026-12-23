package com.example.cacheapp;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * The shape of spring-data-redis 3.2 to 4.2: also {@code evictIfPresent}, {@code invalidate} and {@code retrieve}.
 * With a list of pending reads (the async cache writer) a retrieved future completes when the test runs the list.
 */
public class RedisCache42 extends RedisCache30 {

    private final List<Runnable> pending;

    public RedisCache42(String name, List<Runnable> pending) {
        super(name);
        this.pending = pending;
    }

    @Override
    public boolean evictIfPresent(Object key) {
        boolean present = store.containsKey(key);
        evict(key);
        return present;
    }

    @Override
    public boolean invalidate() {
        boolean notEmpty = !store.isEmpty();
        clear();
        return notEmpty;
    }

    @Override
    public CompletableFuture<?> retrieve(Object key) {
        if (pending == null) {
            return CompletableFuture.completedFuture(toValueWrapper(store.get(key)));
        }
        CompletableFuture<Object> future = new CompletableFuture<>();
        pending.add(() -> future.complete(toValueWrapper(store.get(key))));
        return future;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> CompletableFuture<T> retrieve(Object key, Supplier<CompletableFuture<T>> valueLoader) {
        return retrieve(key).thenCompose(found -> found != null
            ? CompletableFuture.completedFuture((T) ((ValueWrapper) found).get())
            : valueLoader.get().thenApply(value -> {
                store.put(key, toStoreValue(value)); // the cache writer, not put
                return value;
            }));
    }

    /** As 4.2 does: the cache writer loads and stores, without a get or put of the cache. */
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
}
