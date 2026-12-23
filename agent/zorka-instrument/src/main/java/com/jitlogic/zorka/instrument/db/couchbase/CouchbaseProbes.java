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
package com.jitlogic.zorka.instrument.db.couchbase;

import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.db.DbMetrics;

import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.ARG;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.ERR;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.METHOD;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.PORT;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.REQ;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.STATEMENT;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.STATUS;
import static com.jitlogic.zorka.instrument.db.couchbase.CouchbaseRequests.THIS;

/**
 * The Probes of {@code db/couchbase}:
 * <ul>
 *   <li>{@code CB_SEND}: {@code Core.send}, the one point every classic request passes, on the caller's thread: begins
 *       an Async Span keyed by the request. A retry sends the same object again, which begins nothing.</li>
 *   <li>{@code CB_DONE}: {@code BaseRequest.succeed}, {@code fail} and {@code cancel}, which no request class
 *       overrides: ends the Span and records the metric when this call ended it. Unguarded: a request may fail inside
 *       {@code send}, and a continuation of {@code succeed} may send and complete others.</li>
 *   <li>{@code CB_QUERY_PARAMS}, only with {@code sql.params=yes}: the two methods that build a query request; its
 *       parameters are readable only there ({@link CouchbaseParams}).</li>
 *   <li>{@code CB_SPRING_DATA}: the public methods of Spring Data Couchbase's {@code Executable<Op>Support} classes:
 *       requests sent by the thread inside one get {@code spring.data.operation} ({@link TemplateOperation}).</li>
 * </ul>
 */
final class CouchbaseProbes {

    private static final String CORE = "com.couchbase.client.core.Core";
    private static final String REQUEST = "com.couchbase.client.core.msg.Request";
    private static final String QUERY_REQUEST = "com.couchbase.client.core.msg.query.QueryRequest";
    private static final String BASE_REQUEST = "com.couchbase.client.core.msg.BaseRequest";

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final DbMetrics.Operations operations;
    private final boolean dtrace;
    private final CouchbaseRequests requests;
    private final TemplateOperation template = new TemplateOperation();

    /** Null without {@code sql.params}. */
    private final CouchbaseParams params;

    CouchbaseProbes(ModuleContext ctx, DbMetrics.Operations operations, boolean dtrace, CouchbaseParams params) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.operations = operations;
        this.dtrace = dtrace;
        this.requests = new CouchbaseRequests(ctx.dyn());
        this.params = params;
    }

    void register(ProbeGroup group) {
        group.add(send(), done(), springData());
        if (params != null) {
            group.add(queryParams());
        }
    }

    private SpyDefinition send() {
        return spy.instrument("CB_SEND")
            // the argument types are a prefix: also send(Request, boolean)
            .include(spy.byMethod(Spy.AC_PUBLIC, CORE, "send", "void", REQUEST))
            .guard(CouchbaseModule.GROUP)
            .onEnter(spy.fetchArg(REQ, 1),
                (SpyProcessor) requests::sent,
                tracer.asyncBegin(TraceTypes.DB, REQ),
                tracer.asyncAttr(REQ, "db.system.name", DbMetrics.SYSTEM),
                tracer.asyncAttr(REQ, "db.operation.name", DbMetrics.OPERATION),
                tracer.asyncAttr(REQ, "db.namespace", DbMetrics.NAMESPACE),
                tracer.asyncAttr(REQ, "db.collection.name", DbMetrics.COLLECTION),
                tracer.asyncAttr(REQ, "db.query.text", STATEMENT),
                template.read,
                tracer.asyncAttr(REQ, "spring.data.operation", TemplateOperation.FIELD),
                params != null ? (SpyProcessor) params::attributes : null,
                new AgentAttrs(spy, tracer, REQ, ctx.agentAttrs()),
                dtrace ? tracer.asyncInject(REQ, Tracer.DFK_CLIENT, null, null) : null);
    }

    private SpyDefinition done() {
        return spy.instrument("CB_DONE")
            .include(
                spy.byMethod(Spy.AC_PUBLIC, BASE_REQUEST, "succeed", "void", "com.couchbase.client.core.msg.Response"),
                spy.byMethod(Spy.AC_PUBLIC, BASE_REQUEST, "fail", "void", "java.lang.Throwable"),
                spy.byMethod(Spy.AC_PUBLIC, BASE_REQUEST, "cancel", "void",
                    "com.couchbase.client.core.msg.CancellationReason", "java.util.function.Function"))
            .onEnter(spy.fetchArg(REQ, 0), spy.fetchArg(ARG, 1), spy.get(METHOD, ".CTX", "methodName"),
                (SpyProcessor) requests::done,
                tracer.asyncAttr(REQ, "server.address", DbMetrics.SERVER),
                tracer.asyncAttr(REQ, "server.port", PORT),
                tracer.asyncAttr(REQ, "db.response.status_code", STATUS),
                tracer.asyncAttr(REQ, "error.type", Spy.ERROR_TYPE),
                tracer.asyncGet(REQ, "db.system.name", DbMetrics.SYSTEM),
                tracer.asyncGet(REQ, "db.operation.name", DbMetrics.OPERATION),
                tracer.asyncGet(REQ, "db.namespace", DbMetrics.NAMESPACE),
                tracer.asyncGet(REQ, "db.collection.name", DbMetrics.COLLECTION),
                tracer.asyncEnd(REQ, ERR),
                spy.vcmp(Tracer.ASYNC_DURATION, "!=", null),
                operations.stats(spy, Tracer.ASYNC_DURATION));
    }

    private SpyDefinition springData() {
        return spy.instrument("CB_SPRING_DATA")
            .include(spy.byMethod(Spy.AC_PUBLIC,
                "org.springframework.data.couchbase.core.Executable*OperationSupport$Executable*Support", "*", null))
            .guard("spring.data.couchbase")
            .onEnter(spy.fetchArg(THIS, 0), template.enter)
            .onReturn(template.exit)
            .onError(template.exit);
    }

    private SpyDefinition queryParams() {
        return spy.instrument("CB_QUERY_PARAMS")
            .include(
                // private; the fourth argument type moved from core.node to core.topology, so only a prefix is named
                spy.byMethod(0, "com.couchbase.client.core.classic.query.ClassicCoreQueryOps", "queryRequest",
                    QUERY_REQUEST, "java.lang.String", "com.couchbase.client.core.api.query.CoreQueryOptions"),
                spy.byMethod(Spy.AC_PUBLIC, QUERY_REQUEST, "toExecuteRequest", QUERY_REQUEST, "java.lang.String",
                    "java.lang.String", "com.couchbase.client.core.cnc.RequestTracer"))
            .onReturn(spy.fetchArg(THIS, 0), spy.fetchArg(CouchbaseParams.OPTIONS, 2),
                spy.fetchRetVal(REQ), spy.get(METHOD, ".CTX", "methodName"),
                (SpyProcessor) params::built);
    }
}
