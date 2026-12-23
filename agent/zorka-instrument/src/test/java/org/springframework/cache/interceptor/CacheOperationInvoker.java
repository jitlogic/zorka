package org.springframework.cache.interceptor;

/** Fake of Spring's invoker of the cached method. */
public interface CacheOperationInvoker {

    Object invoke();
}
