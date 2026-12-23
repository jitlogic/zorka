package org.springframework.cache.interceptor;

import org.springframework.cache.Cache;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;

/**
 * Fake of Spring's {@code @Cacheable} aspect. {@code args} are the mode ({@code plain}, {@code sync}, {@code async},
 * {@code asyncSync}), the {@link Cache} and the key.
 */
public abstract class CacheAspectSupport {

    protected Object execute(CacheOperationInvoker invoker, Object target, Method method, Object[] args) {
        return execute(invoker, method, args);
    }

    @SuppressWarnings("unchecked")
    private Object execute(CacheOperationInvoker invoker, Method method, Object[] args) {
        String mode = (String) args[0];
        Cache cache = (Cache) args[1];
        Object key = args[2];
        if ("sync".equals(mode)) {
            return cache.get(key, () -> invokeOperation(invoker));
        }
        if ("asyncSync".equals(mode)) {
            return cache.retrieve(key, () -> (CompletableFuture<Object>) invokeOperation(invoker));
        }
        if ("async".equals(mode)) {
            CompletableFuture<?> cached = cache.retrieve(key);
            if (cached != null) {
                return cached.thenApply(w -> ((Cache.ValueWrapper) w).get());
            }
            return ((CompletableFuture<Object>) invokeOperation(invoker)).thenApply(v -> {
                cache.put(key, v);
                return v;
            });
        }
        Cache.ValueWrapper found = cache.get(key);
        if (found != null) {
            return found.get();
        }
        Object value = invokeOperation(invoker);
        cache.put(key, value);
        return value;
    }

    protected Object invokeOperation(CacheOperationInvoker invoker) {
        return invoker.invoke();
    }
}
