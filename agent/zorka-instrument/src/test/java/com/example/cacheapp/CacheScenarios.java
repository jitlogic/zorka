package com.example.cacheapp;

import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.cache.interceptor.CacheAspectSupport;
import org.springframework.cache.interceptor.CacheOperationInvoker;
import org.springframework.cache.transaction.TransactionAwareCacheDecorator;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Entry points of the fake application for the tests, with JDK types only. */
public final class CacheScenarios {

    private CacheScenarios() {
    }

    /** Runs the body in a Span: the test's Probe begins one here. */
    public static Object traced(Callable<?> body) throws Exception {
        return body.call();
    }

    public static Object mapCache(String name) {
        return new ConcurrentMapCache(name);
    }

    public static Object plainCache(String name) {
        return new PlainCache(name);
    }

    public static Object failingCache(String name, RuntimeException failure) {
        return new FailingCache(name, failure);
    }

    /**
     * A cache of a hostile application class: its {@code getName} throws ({@code name} null), and its retrieved
     * futures throw when asked about their state.
     */
    public static Object hostileCache(String name) {
        return new HostileCache(name);
    }

    public static Object redis30(String name) {
        return new RedisCache30(name);
    }

    /** @param pending null for a cache whose futures are done at once */
    public static Object redis42(String name, List<Runnable> pending) {
        return new RedisCache42(name, pending);
    }

    /** @param afterCommit null outside a transaction */
    public static Object decorated(Object cache, List<Runnable> afterCommit) {
        return new TransactionAwareCacheDecorator((Cache) cache, afterCommit);
    }

    private static Object value(Cache.ValueWrapper found) {
        return found == null ? null : found.get();
    }

    public static Object get(Object cache, Object key) {
        return value(((Cache) cache).get(key));
    }

    public static Object getTyped(Object cache, Object key) {
        return ((Cache) cache).get(key, String.class);
    }

    public static Object load(Object cache, Object key, Callable<?> loader) {
        return ((Cache) cache).get(key, loader);
    }

    public static CompletableFuture<?> retrieve(Object cache, Object key) {
        CompletableFuture<?> found = ((Cache) cache).retrieve(key);
        return found == null ? null : found.thenApply(w -> w instanceof Cache.ValueWrapper
            ? ((Cache.ValueWrapper) w).get() : w);
    }

    /** As {@link #retrieve}, but returns the cache's own future. */
    public static CompletableFuture<?> retrieveRaw(Object cache, Object key) {
        return ((Cache) cache).retrieve(key);
    }

    @SuppressWarnings("unchecked")
    public static CompletableFuture<?> retrieveLoading(Object cache, Object key, Supplier<?> loader) {
        return ((Cache) cache).retrieve(key, (Supplier<CompletableFuture<Object>>) loader);
    }

    public static void put(Object cache, Object key, Object value) {
        ((Cache) cache).put(key, value);
    }

    public static Object putIfAbsent(Object cache, Object key, Object value) {
        return value(((Cache) cache).putIfAbsent(key, value));
    }

    public static void evict(Object cache, Object key) {
        ((Cache) cache).evict(key);
    }

    public static boolean evictIfPresent(Object cache, Object key) {
        return ((Cache) cache).evictIfPresent(key);
    }

    public static void clear(Object cache) {
        ((Cache) cache).clear();
    }

    public static boolean invalidate(Object cache) {
        return ((Cache) cache).invalidate();
    }

    public static void clearPattern(Object cache) {
        ((RedisCache30) cache).clear("*");
    }

    /** A {@code @Cacheable} call through the aspect, as a Spring proxy does it. */
    public static Object cacheable(String mode, Object cache, Object key, Callable<?> method) {
        return new Aspect().run(mode, cache, key, method);
    }

    private static final class Aspect extends CacheAspectSupport {

        Object run(String mode, Object cache, Object key, Callable<?> method) {
            CacheOperationInvoker invoker = () -> {
                try {
                    return method.call();
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            return execute(invoker, this, null, new Object[] {mode, cache, key});
        }
    }
}
