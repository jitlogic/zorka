package com.example.ispnapp;

import org.infinispan.client.hotrod.impl.DelegatingRemoteCache;
import org.infinispan.client.hotrod.impl.InvalidatedNearRemoteCache;
import org.infinispan.client.hotrod.impl.RemoteCacheImpl;
import org.infinispan.client.hotrod.impl.RemoteCacheSupport;
import org.infinispan.client.hotrod.impl.Server;
import org.infinispan.client.hotrod.impl.Transport;
import org.infinispan.client.hotrod.impl.operations.Transport14;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * The application of the Hot Rod tests. Options: {@code cache} (name, default {@code orders}), {@code wrap}
 * ({@code delegating} or {@code near}), {@code hit} (the key is in the near cache), {@code transport} (class name,
 * default the 14.0 one), {@code retry} (14.0: every operation is sent twice), {@code wrapped}, {@code direct} and
 * {@code retries} (15.2), {@code refuse} (thrown before a request is made), {@code failure}, {@code failureOnce},
 * {@code timeout}, {@code twice}, {@code conflicts}, {@code then} (the application continues the future with a
 * {@code putAsync} of its own). The key is stored already; keys and values carry {@code s3cret}.
 */
public final class IspnScenarios {

    static final String KEY = "s3cret-key";
    static final String VALUE = "s3cret-value";
    static final String OTHER = "s3cret-other";

    private IspnScenarios() {
    }

    private static RemoteCacheSupport<String, String> cache(Map<String, Object> o) {
        String name = o.containsKey("cache") ? (String) o.get("cache") : "orders";
        Transport transport;
        try {
            transport = o.get("transport") != null
                ? (Transport) Class.forName((String) o.get("transport"), true, IspnScenarios.class.getClassLoader())
                    .getDeclaredConstructor().newInstance()
                : new Transport14();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        RemoteCacheImpl<String, String> impl = new RemoteCacheImpl<String, String>(name, transport);
        impl.seed(KEY, VALUE);
        if (o.get("transport") == null) {
            configure(transport, "retry", o.get("retry") != null);
        } else {
            configure(transport, "wrapped", o.get("wrapped") != null);
            configure(transport, "direct", o.get("direct") != null);
            configure(transport, "retries", o.get("retries") != null ? o.get("retries") : 0);
        }
        Server.refuse = (RuntimeException) o.get("refuse");
        Server.failure = (Throwable) o.get("failure");
        Server.failureOnce = (Throwable) o.get("failureOnce");
        Server.timeout = o.get("timeout") != null;
        Server.twice = o.get("twice") != null;
        Server.conflicts = o.get("conflicts") != null ? (Integer) o.get("conflicts") : 0;
        if ("delegating".equals(o.get("wrap"))) {
            return new DelegatingRemoteCache<String, String>(impl);
        }
        if ("near".equals(o.get("wrap"))) {
            InvalidatedNearRemoteCache<String, String> near = new InvalidatedNearRemoteCache<String, String>(impl);
            if (o.get("hit") != null) {
                near.remember(KEY, VALUE);
            }
            return near;
        }
        return impl;
    }

    private static void configure(Transport transport, String field, Object value) {
        try {
            transport.getClass().getField(field).set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Runs the sync operations named in {@code ops}, in order, on one cache; returns their results or errors. */
    public static List<Object> sync(List<String> ops, Map<String, Object> o) {
        RemoteCacheSupport<String, String> c = cache(o);
        List<Object> ret = new ArrayList<Object>();
        for (String op : ops) {
            try {
                ret.add(sync(c, op));
            } catch (RuntimeException e) {
                ret.add(e);
            }
        }
        return ret;
    }

    private static Object sync(RemoteCacheSupport<String, String> c, String op) {
        Set<String> keys = Collections.singleton(KEY);
        switch (op) {
            case "get": return c.get(KEY);
            case "put": return c.put(KEY, VALUE);
            case "putIfAbsent": return c.putIfAbsent(KEY, VALUE);
            case "replace": return c.replace(KEY, VALUE);
            case "replaceIfSame": return c.replace(KEY, VALUE, OTHER);
            case "remove": return c.remove(KEY);
            case "removeIfSame": return c.remove(KEY, VALUE);
            case "containsKey": return c.containsKey(KEY);
            case "getWithMetadata": return c.getWithMetadata(KEY);
            case "replaceWithVersion": return c.replaceWithVersion(KEY, VALUE, 1);
            case "removeWithVersion": return c.removeWithVersion(KEY, 1);
            case "compute": return c.compute(KEY, (k, v) -> OTHER);
            case "computeIfAbsent": return c.computeIfAbsent("s3cret-new", k -> OTHER);
            case "computeIfPresent": return c.computeIfPresent(KEY, (k, v) -> OTHER);
            case "merge": return c.merge(KEY, VALUE, (a, b) -> b);
            case "putAll": c.putAll(Collections.singletonMap(KEY, VALUE)); return null;
            case "getAll": return c.getAll(keys).size();
            case "size": return c.size();
            case "clear": c.clear(); return null;
            default: throw new IllegalArgumentException(op);
        }
    }

    /**
     * Runs one async operation, delivers the responses and returns {@code result} or {@code error}; {@code open}
     * tells whether the future was open when the method returned.
     */
    public static Map<String, Object> async(String op, Map<String, Object> o) {
        RemoteCacheSupport<String, String> c = cache(o);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        try {
            CompletableFuture<?> f = start(c, op);
            ret.put("open", !f.isDone());
            CompletableFuture<?> all = o.get("then") != null ? f.thenCompose(x -> c.putAsync(KEY, OTHER)) : f;
            Server.answerUntilDone(all);
            all.join();
            ret.put("result", f.join());
        } catch (CompletionException e) {
            ret.put("error", e.getCause());
        } catch (RuntimeException e) {
            ret.put("error", e);
        }
        ret.put("requests", Server.requests);
        return ret;
    }

    private static CompletableFuture<?> start(RemoteCacheSupport<String, String> c, String op) {
        switch (op) {
            case "getAsync": return c.getAsync(KEY);
            case "putAsync": return c.putAsync(KEY, VALUE);
            case "putIfAbsentAsync": return c.putIfAbsentAsync(KEY, VALUE);
            case "replaceAsync": return c.replaceAsync(KEY, OTHER);
            case "replaceAsyncIfSame": return c.replaceAsync(KEY, VALUE, OTHER);
            case "removeAsync": return c.removeAsync(KEY);
            case "removeAsyncIfSame": return c.removeAsync(KEY, VALUE);
            case "containsKeyAsync": return c.containsKeyAsync(KEY);
            case "getWithMetadataAsync": return c.getWithMetadataAsync(KEY);
            case "removeWithVersionAsync": return c.removeWithVersionAsync(KEY, 1);
            case "replaceWithVersionAsync": return c.replaceWithVersionAsync(KEY, VALUE, 1);
            case "computeAsync": return c.computeAsync(KEY, (k, v) -> OTHER);
            case "computeIfAbsentAsync": return c.computeIfAbsentAsync("s3cret-new", k -> OTHER);
            case "computeIfPresentAsync": return c.computeIfPresentAsync(KEY, (k, v) -> OTHER);
            case "putAllAsync": return c.putAllAsync(Collections.singletonMap(KEY, VALUE));
            case "getAllAsync": return c.getAllAsync(Collections.singleton(KEY));
            case "sizeAsync": return c.sizeAsync();
            case "clearAsync": return c.clearAsync();
            default: throw new IllegalArgumentException(op);
        }
    }
}
