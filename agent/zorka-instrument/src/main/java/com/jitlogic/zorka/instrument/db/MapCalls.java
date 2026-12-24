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
package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;

import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * What the Modules of the key/value map clients ({@code db/hazelcast}, {@code db/infinispan}) build their Probes from:
 * one instance per Module, with its Probe Group, {@code db.system.name} and the metric
 * {@code db.client.operation.duration}. The Modules add the matchers. Needs the tracer: the duration of an async
 * operation comes from its Async Span.
 *
 * <p>Span: Trace Type {@code db}; {@code db.system.name}, {@code db.operation.name} (the method called),
 * {@code db.collection.name} (the map's {@code getName()}), {@code error.type}. Keys and values are never read.</p>
 *
 * <p>A sync operation ({@link #sync}) is a Span around the outermost call. An async one is an Async Span: the outermost
 * async method ({@link #async}) fills a per-thread slot, the first network operation on that thread begins the Span on
 * its own key ({@link #begin}), and the hook on its completion ends it ({@link #end}) and records it once. The slot
 * lives no longer than the async method.</p>
 *
 * <p>Record fields: {@code THIS} (the map), {@code ERR} and the metric labels of {@link DbMetrics}.</p>
 */
public final class MapCalls {

    private static final String THIS = "THIS";
    private static final String ERR = "ERR";
    private static final String ARG = "ARG";
    private static final String METHOD = "METHOD";
    private static final String KEY = "KEY";
    private static final String ERROR_TYPE_ATTR = "error.type";

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final DbMetrics.Operations metric;
    private final String guard;
    private final String system;
    private final boolean dtrace;
    private final long traceTime;
    private final SpyProcessor asyncAgentAttrs;
    private final ThreadLocal<Slot> slot = new ThreadLocal<Slot>();

    /** The async call running on a thread. */
    private static final class Slot {
        private final String operation;
        private final String collection;
        /** The key of its Async Span, once begun. */
        private Object key;

        private Slot(String operation, String collection) {
            this.operation = operation;
            this.collection = collection;
        }
    }

    /**
     * @param tm     the tracer Module, with the tracer on
     * @param group  the Module's Probe Group; its name is also the re-entry guard of the calls
     * @param system {@code db.system.name}
     */
    public MapCalls(ModuleContext ctx, TracerModule tm, ProbeGroup group, String system) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.group = group;
        this.metric = DbMetrics.operations(group.metrics());
        this.guard = group.name();
        this.system = system;
        this.dtrace = tm.dtraceEnabled();
        this.traceTime = tm.minTraceTime();
        this.asyncAgentAttrs = new AgentAttrs(spy, tracer, KEY, ctx.agentAttrs());
    }

    /**
     * A sync operation: a Span and a metric record around the outermost call on a thread. The caller adds the matchers.
     */
    public SpyDefinition sync(String name) {
        return spy.instrument(name)
            .guard(guard)
            .onEnter(spy.fetchArg(THIS, 0), spy.get(DbMetrics.OPERATION, ".CTX", "methodName"),
                spy.put(DbMetrics.SYSTEM, system), collection(),
                tracer.begin(TraceTypes.DB, traceTime),
                dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null,
                tracer.formatAttrs(ctx.agentAttrs(), "db.system.name", system),
                tracer.attr("db.operation.name", DbMetrics.OPERATION),
                tracer.attr("db.collection.name", DbMetrics.COLLECTION))
            .onError(spy.fetchError(ERR), thrown())
            .onSubmit(metric.stats(spy, "T"));
    }

    /**
     * An async method: the slot of this thread holds the call while it runs. A method that throws after its Span began
     * ends the Span, as nothing else may. The caller adds the matchers.
     *
     * @param operations the method names that are traced; a matched method of another name only holds the guard
     */
    public SpyDefinition async(String name, Set<String> operations) {
        return spy.instrument(name)
            .guard(guard)
            .onEnter(spy.fetchArg(THIS, 0), spy.get(DbMetrics.OPERATION, ".CTX", "methodName"), open(operations))
            .onError(spy.fetchError(ERR))
            .onSubmit(close());
    }

    /** The last entry processor, so that the slot is filled only when the exit processor will run. */
    private SpyProcessor open(Set<String> operations) {
        return rec -> {
            Object operation = rec.get(DbMetrics.OPERATION);
            if (operations.contains(operation)) {
                slot.set(new Slot((String) operation, nameOf(rec.get(THIS))));
            }
            return rec;
        };
    }

    private SpyProcessor close() {
        return rec -> {
            Slot call = slot.get();
            slot.remove();
            Object err = rec.get(ERR);
            if (call != null && err instanceof Throwable) {
                end(call.key, (Throwable) err);
            }
            return rec;
        };
    }

    /**
     * The first processor of a hook on a network operation: begins the Async Span of the async call running on this
     * thread and drops the record when there is none, or it has its Span already.
     *
     * @param key from the record and the call's map name (null when unknown) the key of the operation, or null when
     *            the operation is not one of this call
     */
    public SpyProcessor begin(BiFunction<Map<String, Object>, String, Object> key) {
        return rec -> {
            Slot call = slot.get();
            if (call == null || call.key != null) {
                return null;
            }
            Object k = key.apply(rec, call.collection);
            if (k == null) {
                return null;
            }
            call.key = k;
            tracer.asyncSpanBegin(TraceTypes.DB, k);
            rec.put(KEY, k);
            asyncAgentAttrs.process(rec);
            tracer.asyncSpanAttr(k, "db.system.name", system);
            tracer.asyncSpanAttr(k, "db.operation.name", call.operation);
            tracer.asyncSpanAttr(k, "db.collection.name", call.collection);
            if (dtrace) {
                tracer.asyncSpanInject(k, Tracer.DFK_CLIENT, null, null);
            }
            return rec;
        };
    }

    /**
     * A hook on the two methods that complete the key of an operation, {@code complete(Object)} and
     * {@code completeExceptionally(Throwable)}: ends its Async Span. The caller adds the matchers.
     */
    public SpyDefinition completion(String name) {
        return spy.instrument(name)
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ARG, 1), spy.get(METHOD, ".CTX", "methodName"), failed());
    }

    private SpyProcessor failed() {
        return rec -> {
            Object arg = rec.get(ARG);
            end(rec.get(THIS), "completeExceptionally".equals(rec.get(METHOD)) && arg instanceof Throwable
                ? (Throwable) arg : null);
            return rec;
        };
    }

    /**
     * Ends the Async Span of an operation and records it; nothing when the key is null or has no open Async Span, so
     * a second completion counts nothing. Call it from the hook on the completion, on any thread.
     */
    public void end(Object key, Throwable error) {
        Object operation = key != null ? tracer.asyncSpanGet(key, "db.operation.name") : null;
        if (operation == null) {
            return;
        }
        Object collection = tracer.asyncSpanGet(key, "db.collection.name");
        String type = error != null ? error.getClass().getName() : null;
        if (type != null) {
            tracer.asyncSpanAttr(key, ERROR_TYPE_ATTR, type);
        }
        long nanos = tracer.asyncSpanEnd(key, error);
        if (nanos >= 0) {
            metric.record(nanos, type, system, null, operation.toString(),
                collection != null ? collection.toString() : null, null);
        }
    }

    /** {@link DbMetrics#COLLECTION} from {@code THIS.getName()}; unset when the object cannot say. */
    private SpyProcessor collection() {
        return rec -> {
            String name = nameOf(rec.get(THIS));
            if (name != null) {
                rec.put(DbMetrics.COLLECTION, name);
            }
            return rec;
        };
    }

    private String nameOf(Object map) {
        Object name = dyn.call(map, "getName");
        return name instanceof String ? (String) name : null;
    }

    /** The class of a thrown error as {@code error.type} of the record and of the Span. */
    private SpyProcessor thrown() {
        return rec -> {
            Object err = rec.get(ERR);
            tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
            if (err != null) {
                String type = err.getClass().getName();
                rec.put(Spy.ERROR_TYPE, type);
                tracer.newAttr(ERROR_TYPE_ATTR, type);
            }
            return rec;
        };
    }
}
