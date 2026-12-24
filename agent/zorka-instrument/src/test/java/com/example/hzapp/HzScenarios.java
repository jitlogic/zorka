package com.example.hzapp;

import com.hazelcast.client.impl.proxy.ClientMapProxy;
import com.hazelcast.client.impl.spi.impl.Cluster;
import com.hazelcast.client.map.impl.nearcache.NearCachedClientMapProxy;
import com.hazelcast.map.IMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * The application of the Hazelcast tests. Options: {@code map} (name, default {@code orders}; {@code null} value: a
 * map whose {@code getName()} throws), {@code near}, {@code hit} (the key is in the near cache), {@code error}
 * (thrown by a sync operation), {@code refuse}, {@code unreachable}, {@code failure}, {@code twice},
 * {@code partitionLookup}. Keys and values carry the marker {@code s3cret}.
 */
public final class HzScenarios {

    static final String KEY = "s3cret-key";
    static final String VALUE = "s3cret-value";

    private HzScenarios() {
    }

    private static ClientMapProxy<String, String> map(Map<String, Object> o) {
        String name = o.containsKey("map") ? (String) o.get("map") : "orders";
        ClientMapProxy<String, String> m = o.get("near") != null
            ? new NearCachedClientMapProxy<String, String>(name) : new ClientMapProxy<String, String>(name);
        m.failure = (RuntimeException) o.get("error");
        m.partitionLookup = o.get("partitionLookup") != null;
        if (o.get("hit") != null) {
            ((NearCachedClientMapProxy<String, String>) m).remember(KEY, VALUE);
        }
        Cluster.refuse = (RuntimeException) o.get("refuse");
        Cluster.unreachable = (Throwable) o.get("unreachable");
        Cluster.failure = (Throwable) o.get("failure");
        Cluster.twice = o.get("twice") != null;
        return m;
    }

    /** Runs the sync operations named in {@code ops}, in order, on one map; returns their results. */
    public static List<Object> sync(List<String> ops, Map<String, Object> o) {
        ClientMapProxy<String, String> m = map(o);
        Set<String> keys = Collections.singleton(KEY);
        List<Object> ret = new ArrayList<Object>();
        for (String op : ops) {
            try {
                ret.add(sync(m, op, keys));
            } catch (RuntimeException e) {
                ret.add(e);
            }
        }
        return ret;
    }

    private static Object sync(ClientMapProxy<String, String> m, String op, Set<String> keys) {
        switch (op) {
            case "get": return m.get(KEY);
            case "put": return m.put(KEY, VALUE);
            case "set": m.set(KEY, VALUE); return null;
            case "remove": return m.remove(KEY);
            case "delete": m.delete(KEY); return null;
            case "containsKey": return m.containsKey(KEY);
            case "putIfAbsent": return m.putIfAbsent(KEY, VALUE);
            case "replace": return m.replace(KEY, VALUE);
            case "tryPut": return m.tryPut(KEY, VALUE, 1, TimeUnit.SECONDS);
            case "putTransient": m.putTransient(KEY, VALUE, 1, TimeUnit.SECONDS); return null;
            case "evict": return m.evict(KEY);
            case "evictAll": m.evictAll(); return null;
            case "clear": m.clear(); return null;
            case "size": return m.size();
            case "getAll": return m.getAll(keys).size();
            case "putAll": m.putAll(Collections.singletonMap(KEY, VALUE)); return null;
            case "keySet": return m.keySet().size();
            case "values": return m.values().size();
            case "entrySet": return m.entrySet().size();
            case "executeOnKey": return m.executeOnKey(KEY, "done");
            case "executeOnKeys": return m.executeOnKeys(keys, "done").size();
            case "executeOnEntries": return m.executeOnEntries("done").size();
            default: throw new IllegalArgumentException(op);
        }
    }

    /**
     * Runs one async operation, delivers the responses and returns {@code result} or {@code error} (the exception the
     * method threw or the future failed with).
     */
    public static Map<String, Object> async(String op, Map<String, Object> o) {
        ClientMapProxy<String, String> m = map(o);
        Map<String, Object> ret = new LinkedHashMap<String, Object>();
        try {
            CompletableFuture<?> f = start(m, op);
            ret.put("open", !f.isDone());
            Cluster.answer();
            ret.put("result", f.join());
        } catch (CompletionException e) {
            ret.put("error", e.getCause());
        } catch (RuntimeException e) {
            ret.put("error", e);
        }
        return ret;
    }

    private static CompletableFuture<?> start(ClientMapProxy<String, String> m, String op) {
        switch (op) {
            case "getAsync": return m.getAsync(KEY);
            case "getAsyncBridge": return ((IMap<String, String>) m).getAsync(KEY).toCompletableFuture();
            case "putAsync": return m.putAsync(KEY, VALUE);
            case "setAsync": return m.setAsync(KEY, VALUE);
            case "removeAsync": return m.removeAsync(KEY);
            case "deleteAsync": return m.deleteAsync(KEY);
            case "submitToKey": return m.submitToKey(KEY, "done");
            case "putAllAsync": return m.putAllAsync(Arrays.stream(new String[]{KEY}).collect(
                java.util.stream.Collectors.toMap(k -> k, k -> VALUE)));
            default: throw new IllegalArgumentException(op);
        }
    }
}
