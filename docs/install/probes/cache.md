---
layout: docs
title: "Probe Group cache"
short: "cache"
comment: "Spring Cache hits, misses and writes"
doc-level: 3
doc-idx-1: 10
doc-idx-2: 60
doc-idx-3: 17
---

The Probe Group `cache` (Module `db/cache`) counts what an application does with its Spring caches: the requests of
each cache by result (`hit`, `miss`) and its writes by operation (`put`, `evict`, `clear`), and it puts the cache name
and result on the current Span. The Probes hook the `org.springframework.cache.Cache` abstraction, so `@Cacheable`,
`@CachePut`, `@CacheEvict` and direct calls of a `Cache` are counted alike, whatever cache is behind them. Cache keys and
values are never read, and no Span is opened for a cache call.

The Module is created by its Module Trigger `org.springframework.cache.`, or listed in `modules`, for example
`modules = init, db/cache`.

## Key and default

- Key `cache.instrument`, default yes; the group is not optional, so `instrument.optional` does not apply. With `cache.instrument = no` no Probe of the group is registered and its metrics are not exported. No data options and no obsolete keys.
- The metrics need no tracer; the Span attributes need `tracer = yes`.

## Libraries and Boot lines

- Library Spring Framework 6.0 to 7.1 (`spring-context`, `spring-context-support`), every Boot line from 3.0 to 4.2. `retrieve` (and with it `@Cacheable` on methods that return a `CompletableFuture` or a reactive type) exists from Spring Framework 6.1 (Boot 3.2).
- Every implementation of `org.springframework.cache.Cache` is covered through the interface: Spring Data Redis's `RedisCache`, the concurrent-map, `NoOpCache`, Caffeine and JCache caches of Spring (and so Ehcache 3 and cache2k behind JCache), cache2k's own Spring cache, the Spring caches of Hazelcast and Infinispan, and an application's own.
- A call counts once: the calls a cache makes on itself or on another cache while it serves a call (the `put` of `RedisCache`'s loader, the `evict` inside a default `evictIfPresent`) are not counted. A `TransactionAwareCacheDecorator` is not counted itself; the call of its target counts, a write deferred to after the commit when it runs.

## Probes

- Probe `CACHE_GET`: hooks `get(Object)` and `get(Object, Class)` of every `Cache` implementation; a request: `hit` when the call returns a value (also a wrapper of a cached null), else `miss`.
- Probe `CACHE_GET_LOADER`: hooks `get(Object, Callable)`; a request: `miss` when the loader ran the `@Cacheable` method, else `hit`.
- Probe `CACHE_RETRIEVE`: hooks `retrieve(Object)` and `retrieve(Object, Supplier)` of `Cache` itself and of implementations; a request: `miss` when the call returns null, else by the value of a done future; a pending future is not counted, unless the `@Cacheable` method ran in the call.
- Probe `CACHE_PUT`: hooks `put` and `putIfAbsent` (`Cache`'s default method and implementations); a `put`, for `putIfAbsent` only when it stored the value.
- Probe `CACHE_EVICT`: hooks `evict` and `evictIfPresent`; an `evict`.
- Probe `CACHE_CLEAR`: hooks `clear()` and `invalidate()`; a `clear`.
- Probe `CACHE_ASPECT`: hooks `org.springframework.cache.interceptor.CacheAspectSupport#execute` (four arguments) and `#invokeOperation`; counts nothing: it tells whether a loader call is Spring's own (`@Cacheable(sync = true)`) and whether it ran the cached method.

A call that ends with an exception is not counted, except a loader call whose `@Cacheable` method ran: that was a miss.

## Trace Types and attributes

- No Trace Type: a cache call is part of the current Span. The Redis commands of a `RedisCache` call are Spans of their own when a Probe Group traces Redis.
- `cache.name`: the name of the cache (`getName()`), set by every counted call.
- `cache.result`: `hit` or `miss`, set by every counted request.
- Names are described in `install/common/names.md`.

## Metrics

The labels are bounded: cache names come from the configuration and the annotations of the application, and
`metrics.series.max` caps the series.

- Metric `cache.requests` (requests, a counter), labels `cache.name` and `cache.result`: Prometheus `cache_requests_total`; Zabbix keys `cache.requests.count[{#NAME},{#RESULT}]` and `cache.requests.discovery`.
- Metric `cache.operations` (writes, a counter), labels `cache.name` and `cache.operation.name` (`put`, `evict`, `clear`): Prometheus `cache_operations_total`; Zabbix keys `cache.operations.count[{#CACHE_NAME},{#CACHE_OPERATION_NAME}]` and `cache.operations.discovery`.

## Template

- File `templates/zabbix7/zorka_cache.yaml`; templates `Zorka cache` and `Zorka cache active`; the items `cache.requests.count[]` and `cache.operations.count[]` with the totals of all caches, and discovery `cache.requests.discovery[]` and `cache.operations.discovery[]` with an item prototype each.

## Limits

- A loader call of the application's own (`get(key, Callable)` or `retrieve(key, Supplier)` outside `@Cacheable`) is not counted and sets no attribute: the loader is the caller's lambda, so a miss cannot be seen.
- Spring Framework 6.0 only (Boot 3.0 and 3.1): a loader call of the application's own (`get(key, Callable)`) made directly in the body of a `@Cacheable` method counts as a `hit`, also when its loader ran, if Spring runs that method without its cache handling: while the cache aspect is not yet initialized (calls during the start of the context), or when the method has no cache operations. From Framework 6.1 on such a call is not counted, like any other of its kind.
- A `retrieve` whose future is still pending when it returns is not counted (a `RedisCache` with asynchronous reads): the agent registers no callback on the application's futures.
- `ConcurrentMapCache.retrieve(key, Supplier)` runs the loader on a `ForkJoinPool` thread, so `@Cacheable(sync = true)` with a `CompletableFuture` on it is normally pending and not counted; when the future is nevertheless done at return, a load counts as a hit.
- The native APIs of in-process caches (Caffeine, JCache, Ehcache 3, cache2k) used without the Spring `Cache` abstraction are not seen, nor are methods outside the interface, such as `RedisCache.clear(String pattern)`.
- A Span with several cache calls shows one `cache.name`, of the last counted call, and one `cache.result`, of the last counted request; the two can come from different calls, also of different caches.
