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
package com.jitlogic.zorka.instrument.db.cassandra;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbParams;
import com.jitlogic.zorka.instrument.db.DbSystems;

import java.net.InetSocketAddress;

/**
 * Probes of the Cassandra java-driver 4.15 to 4.19 (group {@code cassandra}). The driver makes one
 * {@code CqlRequestHandler} per request, for the sync, async and reactive APIs alike; it is the key of the request's
 * {@code db} Async Span.
 *
 * <ul>
 *   <li>{@code CASSANDRA_REQUEST}: {@code scheduleTimeout}, which the constructor runs once on the calling thread, just
 *       before it sends the request: begins the Span with every attribute known by then. Not the constructor's return:
 *       the request may be answered, or fail for want of a node, before that.</li>
 *   <li>{@code CASSANDRA_RESULT}, {@code CASSANDRA_ERROR}: {@code setFinalResult} and {@code setFinalError}, at entry,
 *       so that callbacks of the application are not timed: the server, the end of the Span and
 *       {@code db.client.operation.duration}. Only the first end of a handler finds the Span and counts.</li>
 *   <li>{@code CASSANDRA_TEMPLATE}: the methods of Spring Data Cassandra's templates (outermost, guard
 *       {@value #GUARD_TEMPLATE}): keeps the method name for the requests made on this thread until it returns. The
 *       reactive templates make theirs later, at subscription, and are left out.</li>
 * </ul>
 *
 * <p>Everything needs the tracer, the metric too: its duration and labels come from the Span.</p>
 */
final class CassandraProbes {

    static final String GUARD_TEMPLATE = "cassandra.template";

    private static final String HANDLER = "com.datastax.oss.driver.internal.core.cql.CqlRequestHandler";
    private static final String CALLBACK = HANDLER + "$NodeResponseCallback";

    private static final String SPRING = "org.springframework.data.cassandra.core.";
    /** Every template method but getters; the first letter keeps constructors out. */
    private static final String TEMPLATE_METHODS = "~(?!get|is)[a-zA-Z].*";

    private static final String TEMPLATE_OPERATION = "spring.data.operation";
    private static final String PORT = "server.port";
    private static final String ERROR_TYPE = "error.type";

    private static final String THIS = "THIS";
    private static final String CALL = "CALL";
    private static final String NODE = "NODE";
    private static final String ERR = "ERR";

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final DbMetrics.Operations metric;
    private final CassandraStatements statements;
    private final boolean params;

    /** The outermost template method running on this thread. */
    private final ThreadLocal<String> template = new ThreadLocal<String>();

    CassandraProbes(ModuleContext ctx, ProbeGroup group) {
        this.ctx = ctx;
        this.group = group;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.metric = DbMetrics.operations(group.metrics());
        this.statements = new CassandraStatements(dyn);
        this.params = DbParams.enabled(ctx.config());
    }

    void register() {
        TracerModule tm = ctx.require(TracerModule.class);
        if (!tm.traceEnabled()) {
            ctx.log().info("Cassandra Probes need the tracer (tracer = yes): none registered.");
            return;
        }
        group.add(
            spy.instrument("CASSANDRA_REQUEST")
                .include(spy.byMethod(0, HANDLER, "scheduleTimeout", null, "java.time.Duration", Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(THIS, 0),
                    tracer.asyncBegin(TraceTypes.DB, THIS),
                    spy.put(DbMetrics.SYSTEM, DbSystems.CASSANDRA),
                    statement(),
                    attr(DbMetrics.SYSTEM), attr(DbMetrics.OPERATION), attr(DbMetrics.NAMESPACE),
                    attr(DbMetrics.COLLECTION), attr(CassandraStatements.TEXT), attr(CassandraStatements.BATCH_SIZE),
                    attr(CassandraStatements.CONSISTENCY), attr(TEMPLATE_OPERATION),
                    params ? params() : null,
                    new AgentAttrs(spy, tracer, THIS, ctx.agentAttrs()),
                    tm.dtraceEnabled() ? tracer.asyncInject(THIS, Tracer.DFK_CLIENT, null, null) : null),

            spy.instrument("CASSANDRA_RESULT")
                .include(spy.byMethod(0, HANDLER, "setFinalResult", "void",
                    "com.datastax.oss.protocol.internal.response.Result", "com.datastax.oss.protocol.internal.Frame",
                    "boolean", CALLBACK, Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(CALL, 4), nodeOfCall(), end()),

            spy.instrument("CASSANDRA_ERROR")
                .include(spy.byMethod(0, HANDLER, "setFinalError", "void",
                    "com.datastax.oss.driver.api.core.cql.Statement", "java.lang.Throwable",
                    "com.datastax.oss.driver.api.core.metadata.Node", "int", Spy.SM_NOARGS))
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ERR, 2), spy.fetchArg(NODE, 3), errorType(),
                    attr(ERROR_TYPE), end()),

            spy.instrument("CASSANDRA_TEMPLATE")
                .include(spy.byAnyInterfaceAndMethod(SPRING + "CassandraOperations", TEMPLATE_METHODS),
                    spy.byAnyInterfaceAndMethod(SPRING + "AsyncCassandraOperations", TEMPLATE_METHODS),
                    spy.byAnyInterfaceAndMethod(SPRING + "cql.CqlOperations", TEMPLATE_METHODS),
                    spy.byAnyInterfaceAndMethod(SPRING + "cql.AsyncCqlOperations", TEMPLATE_METHODS))
                .guard(GUARD_TEMPLATE)
                .onEnter(spy.get(TEMPLATE_OPERATION, ".CTX", "methodName"), enterTemplate())
                .onReturn(leaveTemplate())
                .onError(leaveTemplate()));
    }

    private SpyProcessor enterTemplate() {
        return rec -> {
            Object method = rec.get(TEMPLATE_OPERATION);
            if (method instanceof String) {
                template.set((String) method);
            }
            return rec;
        };
    }

    private SpyProcessor leaveTemplate() {
        return rec -> {
            template.remove();
            return rec;
        };
    }

    /** Copies the record field named as an attribute onto the request's Span. */
    private SpyProcessor attr(String name) {
        return tracer.asyncAttr(THIS, name, name);
    }

    /** The attributes of the handler's statement, each in the record field of its name. */
    private SpyProcessor statement() {
        return rec -> {
            Object handler = rec.get(THIS);
            statements.read(dyn.field(handler, "initialStatement"), dyn.field(handler, "keyspace"), rec);
            rec.put(TEMPLATE_OPERATION, template.get());
            return rec;
        };
    }

    /** The parameter values, only on the Span. */
    private SpyProcessor params() {
        return rec -> {
            Object handler = rec.get(THIS);
            statements.params(dyn.field(handler, "initialStatement"))
                .forEach((name, value) -> tracer.asyncSpanAttr(handler, name, value));
            return rec;
        };
    }

    private SpyProcessor nodeOfCall() {
        return rec -> {
            rec.put(NODE, dyn.field(rec.get(CALL), "node"));
            return rec;
        };
    }

    private static SpyProcessor errorType() {
        return rec -> {
            Object e = rec.get(ERR);
            rec.put(ERROR_TYPE, e != null ? e.getClass().getName() : null);
            return rec;
        };
    }

    /** The end of the request's Span, with the server in {@code NODE} and the error in {@code ERR}, and its metric. */
    private SpyProcessor end() {
        return spy.subchain(
            server(), attr(DbMetrics.SERVER), attr(PORT),
            label(DbMetrics.SYSTEM), label(DbMetrics.NAMESPACE), label(DbMetrics.OPERATION),
            label(DbMetrics.COLLECTION),
            tracer.asyncEnd(THIS, ERR),
            metric.stats(spy, Tracer.ASYNC_DURATION));
    }

    private SpyProcessor label(String name) {
        return tracer.asyncGet(THIS, name, name);
    }

    /**
     * Host and port of the node's plain address. {@code EndPoint.resolve()} is never called, as it may ask DNS; an end
     * point behind an SNI proxy (cloud) has no {@code address}, and so no server.
     */
    private SpyProcessor server() {
        return rec -> {
            Object address = dyn.get(dyn.call(rec.get(NODE), "getEndPoint"), ".address");
            if (address instanceof InetSocketAddress) {
                rec.put(DbMetrics.SERVER, ((InetSocketAddress) address).getHostString());
                rec.put(PORT, ((InetSocketAddress) address).getPort());
            }
            return rec;
        };
    }
}
