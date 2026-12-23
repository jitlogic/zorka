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

package com.jitlogic.zorka.instrument.db.elasticsearch;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.http.HttpModule;

import java.util.Map;

/**
 * The Probes of {@code db/elasticsearch}:
 * <ul>
 *   <li>{@code ES_OP}: {@code Transport.performRequest}: the {@code db} Span of a sync call of the Java client and its
 *       record.</li>
 *   <li>{@code ES_LL}: {@code performRequest(Request)} of {@code RestClient} and {@code Rest5Client}: under
 *       {@code ES_OP} it only notes what the request and response say; a call of the low-level client alone gets a
 *       {@code db} Span and a record of its own.</li>
 *   <li>{@code ES_OP_ASYNC}: {@code Transport.performRequestAsync}: no Span, only the call's facts for
 *       {@code ES_LL_ASYNC}.</li>
 *   <li>{@code ES_LL_ASYNC}: {@code performRequestAsync(Request, ResponseListener)}: a {@code db} Async Span keyed by
 *       the listener. Under {@code ES_OP} (the Java client's {@code RetryConfig}) only notes, no Span.</li>
 *   <li>{@code ES_LL_DONE}: {@code onSuccess}, {@code onFailure} of every {@code ResponseListener}: ends the Async Span
 *       of the listener and records it, once.</li>
 *   <li>{@code ES_RETRY}: the private {@code performRequestAsync} of both clients: a retry on an I/O thread opens no
 *       {@code http} Span either.</li>
 *   <li>{@code ES_SPRING_DATA}: the operations of Spring Data's imperative {@code ElasticsearchOperations}: their name
 *       becomes {@code spring.data.operation} of the Spans made inside.</li>
 * </ul>
 * A per-thread {@link EsCall} carries data between nested Probes. {@code ES_OP} puts a new one in place and restores
 * the previous one at exit, so it never outlives the outermost call.
 *
 * The listener and the future are never wrapped or replaced: the listener is only a key.
 *
 * <p>The request is one HTTP request, so the Span stands for it: {@code ES_LL}, {@code ES_LL_ASYNC} and
 * {@code ES_RETRY} hold the guard {@link HttpModule#CLIENT_GUARD} and cover the thread ({@link HttpModule#coverClient}), and the Apache client
 * beneath opens no {@code http} Span, writes no trace header and records no {@code http} metric. Whatever sets thread
 * state is the last ENTER processor, whatever clears it the first ON_SUBMIT one.</p>
 */
final class ElasticsearchProbes {

    private static final String TRANSPORT = "co.elastic.clients.transport.Transport";
    private static final String ENDPOINT_TYPE = "co.elastic.clients.transport.Endpoint";
    private static final String OPTIONS_TYPE = "co.elastic.clients.transport.TransportOptions";
    private static final String LOW_LEVEL_8 = "org.elasticsearch.client.";
    private static final String LOW_LEVEL_9 = "co.elastic.clients.transport.rest5_client.low_level.";
    private static final String TEMPLATE = "org.springframework.data.elasticsearch.core.ElasticsearchOperations";
    private static final String TEMPLATE_GUARD = "spring.data.elasticsearch";
    private static final String[] TEMPLATE_OPERATIONS = {"save", "get", "multiGet", "exists", "delete", "update",
        "bulkIndex", "bulkUpdate", "search", "searchForStream", "multiSearch", "count", "index", "reindex",
        "updateByQuery"};

    /** Record fields. */
    private static final String REQ = "REQ";
    private static final String ENDPOINT = "ENDPOINT";
    private static final String RET = "RET";
    private static final String ERR = "ERR";
    /** Name of the template method. */
    private static final String METHOD = "METHOD";
    /** The application's listener of an async low-level call, the key of its Async Span. */
    private static final String LISTENER = "LISTENER";
    /** What a listener method got: the response or the exception. */
    private static final String OUTCOME = "OUTCOME";
    /** The {@link EsCall} of the thread that a Probe put in place or writes to. */
    private static final String SLOT = "ES_SLOT";
    private static final String PREVIOUS = "ES_PREVIOUS";
    /** The {@link EsCall} of a low-level call that has a Span of its own. */
    private static final String RAW = "ES_RAW";

    private final ThreadLocal<EsCall> current = new ThreadLocal<EsCall>();

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final HttpModule http;
    private final DbMetrics.Operations metric;
    private final boolean dtrace;
    private final long traceTime;

    ElasticsearchProbes(ModuleContext ctx, HttpModule http, DbMetrics.Operations metric, boolean dtrace,
                        long traceTime) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.http = http;
        this.metric = metric;
        this.dtrace = dtrace;
        this.traceTime = traceTime;
    }

    /** @return the calling thread's call; null outside one */
    EsCall current() {
        return current.get();
    }

    void register(ProbeGroup group) {
        group.add(operation(), operationAsync(), lowLevel(), lowLevelAsync(), done(), retry(), springData());
    }

    private SpyDefinition operation() {
        return spy.instrument("ES_OP")
            .include(transport("performRequest", "java.lang.Object"))
            .guard(ElasticsearchModule.GROUP)
            .onEnter(spy.fetchArg(REQ, 1), spy.fetchArg(ENDPOINT, 2),
                tracer.begin(TraceTypes.DB, traceTime),
                agentAttrs(),
                inject(),
                enter(true))
            .onReturn(spy.fetchRetVal(RET))
            .onError(spy.fetchError(ERR))
            .onSubmit(leave(), operationExit(), metric.stats(spy, "T"));
    }

    private SpyDefinition lowLevel() {
        return spy.instrument("ES_LL")
            .include(performRequest(LOW_LEVEL_8, "RestClient"), performRequest(LOW_LEVEL_9, "Rest5Client"))
            .guard(HttpModule.CLIENT_GUARD)
            .onEnter(spy.fetchArg(REQ, 1), lowLevelEnter(), http.coverClient())
            .onReturn(spy.fetchRetVal(RET))
            .onError(spy.fetchError(ERR))
            .onSubmit(http.uncoverClient(), lowLevelExit(), own(), metric.stats(spy, "T"));
    }

    private SpyDefinition operationAsync() {
        return spy.instrument("ES_OP_ASYNC")
            .include(transport("performRequestAsync", "java.util.concurrent.CompletableFuture"))
            .guard(ElasticsearchModule.GROUP)
            .onEnter(spy.fetchArg(REQ, 1), spy.fetchArg(ENDPOINT, 2), enter(false))
            .onSubmit(leave());
    }

    private SpyDefinition lowLevelAsync() {
        return spy.instrument("ES_LL_ASYNC")
            .include(performRequestAsync(LOW_LEVEL_8, "RestClient"),
                performRequestAsync(LOW_LEVEL_9, "Rest5Client"))
            .guard(HttpModule.CLIENT_GUARD)
            .onEnter(spy.fetchArg(REQ, 1), spy.fetchArg(LISTENER, 2), lowLevelAsyncEnter(), http.coverClient())
            .onSubmit(http.uncoverClient());
    }

    /** No re-entry guard: a listener may be completed inside {@code performRequestAsync}, which holds one. */
    private SpyDefinition done() {
        return spy.instrument("ES_LL_DONE")
            .include(listener(LOW_LEVEL_8, "onSuccess", LOW_LEVEL_8 + "Response"),
                listener(LOW_LEVEL_8, "onFailure", "java.lang.Exception"),
                listener(LOW_LEVEL_9, "onSuccess", LOW_LEVEL_9 + "Response"),
                listener(LOW_LEVEL_9, "onFailure", "java.lang.Exception"))
            .onEnter(spy.fetchArg(LISTENER, 0), spy.fetchArg(OUTCOME, 1), asyncEnd(),
                metric.stats(spy, Tracer.ASYNC_DURATION));
    }

    private SpyDefinition retry() {
        return spy.instrument("ES_RETRY")
            .include(retried(LOW_LEVEL_8, "RestClient"), retried(LOW_LEVEL_9, "Rest5Client"))
            .guard(HttpModule.CLIENT_GUARD)
            .onEnter(http.coverClient())
            .onSubmit(http.uncoverClient());
    }

    private SpyDefinition springData() {
        SpyMatcher[] operations = new SpyMatcher[TEMPLATE_OPERATIONS.length];
        for (int i = 0; i < operations.length; i++) {
            operations[i] = spy.byAnyInterfaceAndMethod(TEMPLATE, TEMPLATE_OPERATIONS[i]);
        }
        return spy.instrument("ES_SPRING_DATA")
            .include(operations)
            .guard(TEMPLATE_GUARD)
            .onEnter(spy.get(METHOD, ".CTX", "methodName"), templateEnter())
            .onSubmit(leave());
    }

    /** Puts a new call with the template method's name on the thread. Its guard keeps nested template calls out. */
    private SpyProcessor templateEnter() {
        return rec -> {
            Object method = rec.get(METHOD);
            EsCall call = new EsCall();
            call.templateOperation = method instanceof String ? (String) method : null;
            place(rec, call);
            return rec;
        };
    }

    /** Puts the call on the thread and keeps the one before, also none, for {@link #leave}. */
    private void place(Map<String, Object> rec, EsCall call) {
        EsCall previous = current.get();
        if (previous != null) {
            rec.put(PREVIOUS, previous);
        }
        rec.put(SLOT, call);
        current.set(call);
    }

    private SpyMatcher performRequestAsync(String pkg, String client) {
        return spy.byMethod(Spy.AC_PUBLIC, pkg + client, "performRequestAsync", pkg + "Cancellable", pkg + "Request",
            pkg + "ResponseListener", Spy.SM_NOARGS);
    }

    /** The private overload both the first attempt and every retry go through: three arguments, no result. */
    private SpyMatcher retried(String pkg, String client) {
        return spy.byMethod(0, pkg + client, "performRequestAsync", "void", null, null, null, Spy.SM_NOARGS);
    }

    private SpyMatcher listener(String pkg, String method, String argType) {
        return spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, pkg + "ResponseListener", method, "void", argType,
            Spy.SM_NOARGS);
    }

    private SpyMatcher transport(String method, String returnType) {
        return spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, TRANSPORT, method, returnType, "java.lang.Object",
            ENDPOINT_TYPE, OPTIONS_TYPE, Spy.SM_NOARGS);
    }

    private SpyMatcher performRequest(String pkg, String client) {
        return spy.byMethod(Spy.AC_PUBLIC, pkg + client, "performRequest", pkg + "Response", pkg + "Request",
            Spy.SM_NOARGS);
    }

    private SpyProcessor agentAttrs() {
        return tracer.formatAttrs(ctx.agentAttrs(), "db.system.name", DbSystems.ELASTICSEARCH);
    }

    /** With distributed tracing, {@code span.kind=client}: there is no carrier to write into. */
    private SpyProcessor inject() {
        return dtrace ? tracer.injectContext(Tracer.DFK_CLIENT, null, null) : null;
    }

    /** Puts a new call on the thread for the transport's method in the arguments {@code REQ}, {@code ENDPOINT}. */
    private SpyProcessor enter(final boolean sync) {
        return rec -> {
            EsCall previous = current.get();
            EsCall call = new EsCall();
            call.syncSpan = sync;
            call.templateOperation = previous != null ? previous.templateOperation : null;
            call.operation = EsCall.operation(dyn, rec.get(ENDPOINT));
            call.batchSize = EsCall.batchSize(dyn, rec.get(REQ));
            place(rec, call);
            return rec;
        };
    }

    /** The thread's call from before the Probe, also none. The record keeps the Probe's own. */
    private SpyProcessor leave() {
        return rec -> {
            if (rec.get(SLOT) instanceof EsCall) {
                Object previous = rec.get(PREVIOUS);
                if (previous instanceof EsCall) {
                    current.set((EsCall) previous);
                } else {
                    current.remove();
                }
            }
            return rec;
        };
    }

    private SpyProcessor operationExit() {
        return rec -> {
            Object slot = rec.get(SLOT);
            if (!(slot instanceof EsCall)) {
                return null;
            }
            EsCall call = (EsCall) slot;
            Integer failedItems = EsCall.failedItems(dyn, rec.get(RET));
            finish(rec, call, rec.get(ERR));
            if (failedItems != null) {
                tracer.newAttr("elasticsearch.bulk.failed_items", failedItems);
            }
            return rec;
        };
    }

    /**
     * Under {@code ES_OP} (its call says so) the request's facts go into its call. Else the low-level client is used
     * alone: its own {@code db} Span begins on this frame.
     */
    private SpyProcessor lowLevelEnter() {
        final SpyProcessor begin = tracer.begin(TraceTypes.DB, traceTime);
        final SpyProcessor agentAttrs = agentAttrs();
        final SpyProcessor inject = inject();
        return rec -> {
            EsCall call = current.get();
            if (call != null && call.syncSpan) {
                call.request(dyn, rec.get(REQ));
                rec.put(SLOT, call);
                return rec;
            }
            EsCall own = new EsCall();
            own.templateOperation = call != null ? call.templateOperation : null;
            own.request(dyn, rec.get(REQ));
            begin.process(rec);
            agentAttrs.process(rec);
            if (inject != null) {
                inject.process(rec);
            }
            rec.put(RAW, own);
            return rec;
        };
    }

    /** Status, server and cluster name of the response, also of a {@code ResponseException}'s. */
    private SpyProcessor lowLevelExit() {
        return rec -> {
            Object error = rec.get(ERR);
            Object response = error != null ? EsCall.responseOf(dyn, error) : rec.get(RET);
            Object slot = rec.get(SLOT);
            if (slot instanceof EsCall) {
                ((EsCall) slot).response(dyn, response);
            }
            Object own = rec.get(RAW);
            if (own instanceof EsCall) {
                ((EsCall) own).response(dyn, response);
                finish(rec, (EsCall) own, error);
            }
            return rec;
        };
    }

    /**
     * Begins the Async Span of a low-level async call under its listener, with what the request and the thread's call
     * say. A listener with an open Async Span keeps it (the first begin wins). Under {@code ES_OP} no Span: the
     * request's facts go into that call.
     */
    private SpyProcessor lowLevelAsyncEnter() {
        return rec -> {
            Object listener = rec.get(LISTENER);
            EsCall call = current.get();
            if (call != null && call.syncSpan) {
                call.request(dyn, rec.get(REQ));
                return rec;
            }
            if (listener == null || open(listener)) {
                return rec;
            }
            EsCall own = new EsCall();
            own.request(dyn, rec.get(REQ));
            if (call != null) {
                own.operation = call.operation;
                own.batchSize = call.batchSize;
                own.templateOperation = call.templateOperation;
            }
            tracer.asyncSpanBegin(TraceTypes.DB, listener);
            for (Map.Entry<String, String> e : ctx.agentAttrs().entrySet()) {
                tracer.asyncSpanAttr(listener, e.getKey(), e.getValue());
            }
            tracer.asyncSpanAttr(listener, DbMetrics.SYSTEM, DbSystems.ELASTICSEARCH);
            own.attributes((name, value) -> tracer.asyncSpanAttr(listener, name, value));
            if (dtrace) {
                tracer.asyncSpanInject(listener, Tracer.DFK_CLIENT, null, null);
            }
            return rec;
        };
    }

    /**
     * Ends the Async Span of the listener with what the response or exception says, and leaves its labels and duration
     * in the record for the metric. Drops the record when this call ended no Span of the Module: a second completion, a
     * listener without one. A status of 400 or more that is no exception gives {@code error.type} and counts as an
     * error, but does not force the trace to be submitted.
     */
    private SpyProcessor asyncEnd() {
        return rec -> {
            Object listener = rec.get(LISTENER);
            if (listener == null || !open(listener)) {
                return null;
            }
            Object outcome = rec.get(OUTCOME);
            Object error = outcome instanceof Throwable ? outcome : null;
            EsCall call = new EsCall();
            call.response(dyn, error != null ? EsCall.responseOf(dyn, error) : outcome);
            if (call.status == null) {
                call.status = EsCall.statusOf(dyn, error);
            }
            String errorType = EsCall.errorType(call.status, error);
            call.attributes((name, value) -> tracer.asyncSpanAttr(listener, name, value));
            if (errorType != null) {
                tracer.asyncSpanAttr(listener, "error.type", errorType);
            }

            labels(rec, call.namespace, tracer.asyncSpanGet(listener, DbMetrics.OPERATION),
                tracer.asyncSpanGet(listener, DbMetrics.COLLECTION), call.serverAddress);
            long duration = tracer.asyncSpanEnd(listener, error);
            if (duration < 0) {
                return null;
            }
            rec.put(Tracer.ASYNC_DURATION, duration);
            if (errorType != null) {
                rec.put(Spy.ERROR_TYPE, errorType);
                spy.markError(rec);
            }
            return rec;
        };
    }

    /** @return true when the object has an open Async Span of this Module */
    private boolean open(Object key) {
        return DbSystems.ELASTICSEARCH.equals(tracer.asyncSpanGet(key, DbMetrics.SYSTEM));
    }

    /** Passes the record of a low-level call with a Span of its own: only that one is a record of the metric. */
    private SpyProcessor own() {
        return rec -> rec.get(RAW) instanceof EsCall ? rec : null;
    }

    /**
     * Writes the attributes of a sync call to its Span, the current one, marks it when the call failed (a status of 400
     * or more, or an exception) and puts the metric's labels into the record. An exception also keeps the trace; a
     * status returned normally does not: a missing document is everyday traffic.
     */
    private void finish(Map<String, Object> rec, EsCall call, Object error) {
        if (call.status == null) {
            call.status = EsCall.statusOf(dyn, error);
        }
        call.attributes(tracer::newAttr);
        String errorType = EsCall.errorType(call.status, error);
        if (errorType != null) {
            tracer.newAttr("error.type", errorType);
            rec.put(Spy.ERROR_TYPE, errorType);
            spy.markError(rec);
            tracer.newFlags(error != null ? Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK : Tracer.ERROR_MARK);
        }
        labels(rec, call.namespace, call.operationName(), call.collection, call.serverAddress);
    }

    /** Puts the metric's labels into the record; a null one is absent. */
    private static void labels(Map<String, Object> rec, Object namespace, Object operation, Object collection,
                               Object server) {
        rec.put(DbMetrics.SYSTEM, DbSystems.ELASTICSEARCH);
        rec.put(DbMetrics.NAMESPACE, namespace);
        rec.put(DbMetrics.OPERATION, operation);
        rec.put(DbMetrics.COLLECTION, collection);
        rec.put(DbMetrics.SERVER, server);
    }
}
