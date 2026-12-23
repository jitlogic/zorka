/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.cache;

import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The Probes of Spring's cache abstraction (Spring Framework 6.0–7.1). One logical call counts once: the calls made
 * inside a cache call get no frame of {@link CacheCalls}, and the calls on a {@code TransactionAwareCacheDecorator}
 * are left to its target.
 *
 * <p>A loader ({@code get(key, Callable)}, {@code retrieve(key, Supplier)}) is the caller's lambda, so a miss shows
 * only when it runs the cached method through {@code CacheAspectSupport.invokeOperation} ({@code CACHE_ASPECT}).
 * Loader calls made outside {@code CacheAspectSupport.execute} are not counted. No callback is registered on a future: a
 * {@code retrieve} whose future is still pending on return is not counted, unless the cached method ran.</p>
 *
 * <p>Probes read the cache's {@code getName()}, whether a returned value is null and whether a returned future is
 * done; never a key or a value.</p>
 *
 * <p>Record fields: {@code THIS}, {@code RET}, {@code METHOD}, {@code SIGNATURE} (fetched), {@code CACHE_FRAME} (the
 * open frame), {@code CACHE_NAME} and {@code CACHE_RESULT} (set when a call is counted).</p>
 */
final class CacheProbes {

    static final String CACHE = "org.springframework.cache.Cache";
    static final String ASPECT = "org.springframework.cache.interceptor.CacheAspectSupport";
    static final String INVOKER = "org.springframework.cache.interceptor.CacheOperationInvoker";

    static final String THIS = "THIS";
    static final String RET = "RET";
    static final String METHOD = "METHOD";
    static final String SIGNATURE = "SIGNATURE";
    static final String FRAME = "CACHE_FRAME";
    static final String NAME = "CACHE_NAME";
    static final String RESULT = "CACHE_RESULT";

    static final String HIT = "hit";
    static final String MISS = "miss";

    private static final TypeCheck DECORATOR =
        TypeCheck.of("org.springframework.cache.transaction.TransactionAwareCacheDecorator");

    private static final String OBJECT = "java.lang.Object";
    private static final String SUPPLIER = "java.util.function.Supplier";

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final boolean trace;
    private final CounterMetric requests;
    private final CounterMetric operations;
    final CacheCalls calls = new CacheCalls();

    CacheProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.group = group;
        this.trace = ctx.require(TracerModule.class).traceEnabled();
        this.requests = group.metrics().counter("cache.requests", "{request}", "cache.requests",
            "cache.name", "cache.result");
        this.operations = group.metrics().counter("cache.operations", "{operation}", "cache.operations",
            "cache.name", "cache.operation.name");
    }

    void register() {
        group.add(
            probe("CACHE_GET")
                .onReturn(spy.fetchRetVal(RET), got(), requestAttributes())
                .onError(leave())
                .include(implementations("get", OBJECT))
                .include(implementations("get", OBJECT, "java.lang.Class")),
            spy.instrument("CACHE_GET_LOADER")
                .onEnter(spy.fetchArg(THIS, 0), loader())
                .onReturn(loaded(), requestAttributes())
                .onError(failed(), requestAttributes())
                .include(implementations("get", OBJECT, "java.util.concurrent.Callable")),
            // the default methods of Cache itself throw, until an implementation overrides them
            spy.instrument("CACHE_RETRIEVE")
                .onEnter(spy.fetchArg(THIS, 0), spy.get(SIGNATURE, ".CTX", "methodSignature"), retrieving())
                .onReturn(spy.fetchRetVal(RET), retrieved(), requestAttributes())
                .onError(failed(), requestAttributes())
                .include(implementations("retrieve", OBJECT))
                .include(implementations("retrieve", OBJECT, SUPPLIER))
                .include(defaultMethod("retrieve", OBJECT))
                .include(defaultMethod("retrieve", OBJECT, SUPPLIER)),
            probe("CACHE_PUT")
                .onReturn(spy.fetchRetVal(RET), put(), operationAttributes())
                .onError(leave())
                .include(implementations("put", OBJECT, OBJECT))
                .include(implementations("putIfAbsent", OBJECT, OBJECT))
                .include(defaultMethod("putIfAbsent", OBJECT, OBJECT)),
            probe("CACHE_EVICT")
                .onReturn(operation("evict"), operationAttributes())
                .onError(leave())
                .include(implementations("evict", OBJECT))
                .include(implementations("evictIfPresent", OBJECT))
                .include(defaultMethod("evictIfPresent", OBJECT)),
            probe("CACHE_CLEAR")
                .onReturn(operation("clear"), operationAttributes())
                .onError(leave())
                .include(implementations("clear"))
                .include(implementations("invalidate"))
                .include(defaultMethod("invalidate")),
            spy.instrument("CACHE_ASPECT")
                .onEnter(spy.get(METHOD, ".CTX", "methodName"), aspect())
                .onReturn(leave())
                .onError(leave())
                // the private execute of the aspect has three arguments and is not matched
                .include(spy.byMethod(0, ASPECT, "execute", null, exactly(new String[] {INVOKER, OBJECT,
                    "java.lang.reflect.Method", "java.lang.Object[]"})))
                .include(spy.byMethod(0, ASPECT, "invokeOperation", null, exactly(new String[] {INVOKER}))));
    }

    /** A Probe whose entry opens a cache call. */
    private SpyDefinition probe(String name) {
        return spy.instrument(name).onEnter(spy.fetchArg(THIS, 0), call());
    }

    /** The public methods of that name and exactly these argument types in every implementation of {@code Cache}. */
    private SpyMatcher implementations(String method, String... argTypes) {
        return spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, CACHE, method, null, exactly(argTypes));
    }

    /** A default method of {@code Cache} itself. */
    private SpyMatcher defaultMethod(String method, String... argTypes) {
        return spy.byMethod(Spy.AC_PUBLIC, CACHE, method, null, exactly(argTypes));
    }

    private static String[] exactly(String[] argTypes) {
        String[] ret = new String[argTypes.length + 1];
        System.arraycopy(argTypes, 0, ret, 0, argTypes.length);
        ret[argTypes.length] = Spy.SM_NOARGS;
        return ret;
    }

    private SpyProcessor call() {
        return rec -> {
            if (!DECORATOR.is(rec.get(THIS))) {
                rec.put(FRAME, calls.call());
            }
            return rec;
        };
    }

    private SpyProcessor loader() {
        return rec -> {
            if (!DECORATOR.is(rec.get(THIS))) {
                rec.put(FRAME, calls.loader());
            }
            return rec;
        };
    }

    /** {@code retrieve} with a Supplier is a loader call. */
    private SpyProcessor retrieving() {
        SpyProcessor call = call();
        SpyProcessor loader = loader();
        return rec -> {
            Object signature = rec.get(SIGNATURE);
            boolean loading = signature instanceof String
                && ((String) signature).contains("java/util/function/Supplier");
            return (loading ? loader : call).process(rec);
        };
    }

    private SpyProcessor aspect() {
        return rec -> {
            rec.put(FRAME, "invokeOperation".equals(rec.get(METHOD)) ? calls.invokeOperation() : calls.execute());
            return rec;
        };
    }

    /** Closes the frame of the record; null for a nested call. */
    private CacheCalls.Frame close(Map<String, Object> rec) {
        Object frame = rec.get(FRAME);
        if (!(frame instanceof CacheCalls.Frame)) {
            return null;
        }
        calls.exit((CacheCalls.Frame) frame);
        return (CacheCalls.Frame) frame;
    }

    private SpyProcessor leave() {
        return rec -> {
            close(rec);
            return rec;
        };
    }

    private SpyProcessor got() {
        return rec -> {
            if (close(rec) != null) {
                request(rec, rec.get(RET) != null ? HIT : MISS);
            }
            return rec;
        };
    }

    /** A returned loader call: a miss when the cached method ran, else a hit (also of a cached null). */
    private SpyProcessor loaded() {
        return rec -> {
            CacheCalls.Frame frame = close(rec);
            if (frame != null && frame.kind == CacheCalls.Kind.LOADER) {
                request(rec, frame.loaded() ? MISS : HIT);
            }
            return rec;
        };
    }

    /** A call that threw is not counted, unless the cached method ran in it: that was a miss. */
    private SpyProcessor failed() {
        return rec -> {
            CacheCalls.Frame frame = close(rec);
            if (frame != null && frame.loaded()) {
                request(rec, MISS);
            }
            return rec;
        };
    }

    private SpyProcessor retrieved() {
        return rec -> {
            CacheCalls.Frame frame = close(rec);
            if (frame != null && frame.kind != CacheCalls.Kind.SILENT) {
                String result = frame.loaded() ? MISS
                    : outcome(rec.get(RET), frame.kind == CacheCalls.Kind.LOADER);
                if (result != null) {
                    request(rec, result);
                }
            }
            return rec;
        };
    }

    /**
     * The result a retrieved future stands for, when it is known now: null (no mapping at once) is a miss; a done
     * future of a loader call that did not run the cached method is a hit; else the future's value decides. Null for
     * a future that is pending or failed, and for anything else.
     */
    private static String outcome(Object returned, boolean loader) {
        if (returned == null) {
            return MISS;
        }
        if (!(returned instanceof CompletableFuture)) {
            return null;
        }
        CompletableFuture<?> future = (CompletableFuture<?>) returned;
        try {
            if (!future.isDone() || future.isCompletedExceptionally()) {
                return null;
            }
            return loader || future.getNow(null) != null ? HIT : MISS;
        } catch (RuntimeException | LinkageError e) {
            return null; // a future of the application's own class
        }
    }

    /** {@code put} returns nothing, {@code putIfAbsent} the value that kept it from putting. */
    private SpyProcessor put() {
        return rec -> {
            if (close(rec) != null && rec.get(RET) == null) {
                operation(rec, "put");
            }
            return rec;
        };
    }

    private SpyProcessor operation(String operation) {
        return rec -> {
            if (close(rec) != null) {
                operation(rec, operation);
            }
            return rec;
        };
    }

    private void request(Map<String, Object> rec, String result) {
        String name = name(rec.get(THIS));
        requests.add(1, name, result);
        rec.put(NAME, name);
        rec.put(RESULT, result);
    }

    private void operation(Map<String, Object> rec, String operation) {
        String name = name(rec.get(THIS));
        operations.add(1, name, operation);
        rec.put(NAME, name);
    }

    /** The cache's name; null when it has none or cannot be asked. */
    private String name(Object cache) {
        try {
            CacheView view = dyn.as(CacheView.class, cache);
            Object name = view != null ? view.getName() : null;
            return name instanceof String ? (String) name : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** {@code cache.name} and {@code cache.result} of the current Span; nothing when the call was not counted. */
    private SpyProcessor requestAttributes() {
        return trace ? spy.subchain(tracer.attr("cache.name", NAME), tracer.attr("cache.result", RESULT)) : null;
    }

    private SpyProcessor operationAttributes() {
        return trace ? tracer.attr("cache.name", NAME) : null;
    }
}
