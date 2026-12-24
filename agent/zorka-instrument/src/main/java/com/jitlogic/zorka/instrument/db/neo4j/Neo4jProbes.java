/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.instrument.db.neo4j;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;
import com.jitlogic.zorka.instrument.db.DbParams;
import com.jitlogic.zorka.instrument.db.DbSystems;

import java.util.Map;

/**
 * The Probes of {@code db/neo4j}. A query's Async Span is begun on the calling thread, keyed by its {@code Query}, and
 * moved to the handler that the driver makes for the server's answer, which arrives on another thread.
 * <ul>
 *   <li>{@code NEO4J_RUN}: {@code runAsync} and {@code runRx} of the session and of the transaction, where every API
 *       of the driver ends: begins the Span, and ends it when the call throws.</li>
 *   <li>{@code NEO4J_SLOT_A}, {@code NEO4J_HANDLER_A} (driver 5.13 to 5.25): the handler does not know its query, but
 *       the protocol builds it inside the call that sends the query: that call keeps its query for the thread, and the
 *       constructor takes over the query's Span and names the server. The driver's own queries (routing) began no
 *       Span, so there is nothing to take.</li>
 *   <li>{@code NEO4J_HANDLER_B} (driver 5.28 and 6.x): the constructor of the three handlers that hold their query,
 *       before anything is sent: takes over the Span and names the server.</li>
 *   <li>{@code NEO4J_SPRING_DATA}: the operations of Spring Data Neo4j's template (outermost, guard
 *       {@value #GUARD_TEMPLATE}): keeps the method name for the queries run on this thread until it returns. The
 *       reactive template runs its queries later, at subscription, and is left out.</li>
 *   <li>{@code NEO4J_DONE}: the handler's outcome methods, at entry, so that nothing of the application is timed: ends
 *       the Span and records the metric when this call ended it. Unguarded: an ignored run is also reported to
 *       {@code onError}, where nothing is left to end.</li>
 * </ul>
 * <p>The handlers of the two driver generations do not exist in each other, so all are registered side by side.</p>
 */
final class Neo4jProbes {

    static final String GUARD_TEMPLATE = "spring.data.neo4j";

    private static final String DRIVER = "org.neo4j.driver.internal.";
    private static final String SESSION = DRIVER + "async.NetworkSession";
    private static final String TRANSACTION = DRIVER + "async.UnmanagedTransaction";
    private static final String CURSOR = DRIVER + "cursor.ResultCursorImpl";
    private static final String SESSION_RX = SESSION + "$RunRxResponseHandler";
    private static final String TRANSACTION_RX = TRANSACTION + "$RunRxResponseHandler";

    private static final String PROTOCOL = DRIVER + "messaging.BoltProtocol";
    private static final String RUN_HANDLER = DRIVER + "handlers.RunResponseHandler";

    private static final String QUERY_TYPE = "org.neo4j.driver.Query";
    private static final String TEMPLATE = "org.springframework.data.neo4j.core.Neo4jOperations";
    /** The operations of the template that send a query. */
    private static final String TEMPLATE_METHODS = "~(count|deleteAll|deleteAllById|deleteById|deleteByIdWithVersion"
        + "|existsById|findAll|findAllById|findById|findOne|save|saveAll)";
    private static final TypeCheck NEO4J_EXCEPTION = TypeCheck.of("org.neo4j.driver.exceptions.Neo4jException");

    /** The code of the exceptions the driver makes itself. */
    private static final String NO_CODE = "N/A";

    private static final String TEXT = "db.query.text";
    private static final String TEMPLATE_OPERATION = "spring.data.operation";
    private static final String STATUS = "db.response.status_code";
    private static final String PORT = "server.port";
    private static final String ERROR_TYPE = "error.type";
    private static final String IGNORED = "ignored";

    private static final String QUERY = "QUERY";
    private static final String THIS = "THIS";
    private static final String ARG = "ARG";
    private static final String METHOD = "METHOD";
    private static final String ERR = "ERR";

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final DbMetrics.Operations operations;
    private final boolean dtrace;
    private final boolean params;

    /** The outermost template operation running on this thread. */
    private final ThreadLocal<String> template = new ThreadLocal<String>();

    /** Generation A: the query this thread is sending. */
    private final ThreadLocal<Object> sending = new ThreadLocal<Object>();

    Neo4jProbes(ModuleContext ctx, DbMetrics.Operations operations, boolean dtrace) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.operations = operations;
        this.dtrace = dtrace;
        this.params = DbParams.enabled(ctx.config());
    }

    void register(ProbeGroup group) {
        group.add(run(), slotA(), handlerA(), handlerB(), done(), springData());
    }

    private SpyDefinition run() {
        return spy.instrument("NEO4J_RUN")
            // the argument types are a prefix: every arity
            .include(spy.byMethod(Spy.AC_PUBLIC, SESSION, "~(runAsync|runRx)", null, QUERY_TYPE),
                spy.byMethod(Spy.AC_PUBLIC, TRANSACTION, "~(runAsync|runRx)", null, QUERY_TYPE))
            .guard(Neo4jModule.GROUP)
            .onEnter(spy.fetchArg(QUERY, 1),
                tracer.asyncBegin(TraceTypes.DB, QUERY),
                spy.put(DbMetrics.SYSTEM, DbSystems.NEO4J),
                (SpyProcessor) this::statement,
                tracer.asyncAttr(QUERY, DbMetrics.SYSTEM, DbMetrics.SYSTEM),
                tracer.asyncAttr(QUERY, DbMetrics.OPERATION, DbMetrics.OPERATION),
                tracer.asyncAttr(QUERY, TEXT, TEXT),
                tracer.asyncAttr(QUERY, TEMPLATE_OPERATION, TEMPLATE_OPERATION),
                params ? (SpyProcessor) this::parameters : null,
                new AgentAttrs(spy, tracer, QUERY, ctx.agentAttrs()),
                dtrace ? tracer.asyncInject(QUERY, Tracer.DFK_CLIENT, null, null) : null)
            .onError(spy.fetchError(ERR), (SpyProcessor) this::failure, end(QUERY));
    }

    private SpyDefinition springData() {
        return spy.instrument("NEO4J_SPRING_DATA")
            .include(spy.byAnyInterfaceAndMethod(TEMPLATE, TEMPLATE_METHODS))
            .guard(GUARD_TEMPLATE)
            .onEnter(spy.get(TEMPLATE_OPERATION, ".CTX", "methodName"), (SpyProcessor) rec -> {
                template.set((String) rec.get(TEMPLATE_OPERATION));
                return rec;
            })
            .onReturn((SpyProcessor) this::leaveTemplate)
            .onError((SpyProcessor) this::leaveTemplate);
    }

    private Map<String, Object> leaveTemplate(Map<String, Object> rec) {
        template.remove();
        return rec;
    }

    private SpyDefinition slotA() {
        return spy.instrument("NEO4J_SLOT_A")
            .include(spy.byAnyInterfaceAndMethod(PROTOCOL, "runInAutoCommitTransaction"),
                spy.byAnyInterfaceAndMethod(PROTOCOL, "runInUnmanagedTransaction"))
            .onEnter(spy.fetchArg(QUERY, 2), (SpyProcessor) rec -> {
                sending.set(rec.get(QUERY));
                return rec;
            })
            .onReturn((SpyProcessor) this::sent)
            .onError((SpyProcessor) this::sent);
    }

    private Map<String, Object> sent(Map<String, Object> rec) {
        sending.remove();
        return rec;
    }

    private SpyDefinition handlerA() {
        return spy.instrument("NEO4J_HANDLER_A")
            .include(spy.byMethod(0, RUN_HANDLER, "<init>", null))
            .onReturn(spy.fetchArg(THIS, 0), takeOver(rec -> {
                rec.put(QUERY, sending.get());
                return rec;
            }));
    }

    private SpyDefinition handlerB() {
        return spy.instrument("NEO4J_HANDLER_B")
            .include(spy.byMethod(0, CURSOR, "<init>", null),
                spy.byMethod(0, SESSION_RX, "<init>", null),
                spy.byMethod(0, TRANSACTION_RX, "<init>", null))
            .onReturn(spy.fetchArg(THIS, 0), takeOver((SpyProcessor) this::handlerQuery));
    }

    private SpyDefinition done() {
        return spy.instrument("NEO4J_DONE")
            .include(
                spy.byMethod(0, CURSOR, "onRunSummary", "void"),
                spy.byMethod(0, CURSOR, "onError", "void", "java.lang.Throwable"),
                spy.byMethod(0, CURSOR, "onIgnored", "void", Spy.SM_NOARGS),
                spy.byMethod(0, SESSION_RX, "onRunSummary", "void"),
                spy.byMethod(0, SESSION_RX, "onError", "void", "java.lang.Throwable"),
                spy.byMethod(0, SESSION_RX, "onIgnored", "void", Spy.SM_NOARGS),
                spy.byMethod(0, TRANSACTION_RX, "onRunSummary", "void"),
                spy.byMethod(0, TRANSACTION_RX, "onError", "void", "java.lang.Throwable"),
                spy.byMethod(0, TRANSACTION_RX, "onIgnored", "void", Spy.SM_NOARGS),
                spy.byMethod(0, RUN_HANDLER, "onSuccess", "void", "java.util.Map"),
                spy.byMethod(0, RUN_HANDLER, "onFailure", "void", "java.lang.Throwable"))
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchOptArg(ARG, 1), spy.get(METHOD, ".CTX", "methodName"),
                (SpyProcessor) Neo4jProbes::outcome,
                (SpyProcessor) this::failure,
                end(THIS));
    }

    /** Moves the Span of the handler's query, put in {@code QUERY}, to the handler and names its server. */
    private SpyProcessor takeOver(SpyProcessor query) {
        return spy.subchain(query,
            tracer.asyncRekey(QUERY, THIS),
            this::server,
            tracer.asyncAttr(THIS, DbMetrics.SERVER, DbMetrics.SERVER),
            tracer.asyncAttr(THIS, PORT, PORT));
    }

    /** The end of the Span of the key, with the error in {@code ERR}, and its metric when this call ended it. */
    private SpyProcessor end(String key) {
        return spy.subchain(
            tracer.asyncAttr(key, ERROR_TYPE, Spy.ERROR_TYPE),
            tracer.asyncAttr(key, STATUS, STATUS),
            tracer.asyncGet(key, DbMetrics.SYSTEM, DbMetrics.SYSTEM),
            tracer.asyncGet(key, DbMetrics.OPERATION, DbMetrics.OPERATION),
            tracer.asyncGet(key, DbMetrics.SERVER, DbMetrics.SERVER),
            tracer.asyncEnd(key, ERR),
            spy.vcmp(Tracer.ASYNC_DURATION, "!=", null),
            operations.stats(spy, Tracer.ASYNC_DURATION));
    }

    /** The values of the query's parameters by name, only on the Span; no more are read than it takes. */
    private Map<String, Object> parameters(Map<String, Object> rec) {
        Object query = rec.get(QUERY);
        Object parameters = dyn.call(query, "parameters");
        DbParams.Values values = new DbParams.Values();
        try {
            for (Object key : dyn.each(dyn.call(parameters, "keys"))) {
                if (values.size() == DbParams.MAX_VALUES) {
                    break;
                }
                if (key instanceof String) {
                    values.set((String) key, dyn.call(dyn.call(parameters, "get", key), "asObject"));
                }
            }
        } catch (RuntimeException | LinkageError e) {
            // a collection that fails: the values read so far
        }
        values.forEach((name, value) -> tracer.asyncSpanAttr(query, name, value));
        return rec;
    }

    /** The text of the query and its operation. Its {@code toString} holds the parameter values and is never called. */
    private Map<String, Object> statement(Map<String, Object> rec) {
        Object text = dyn.call(rec.get(QUERY), "text");
        String statement = text instanceof String ? (String) text : null;
        rec.put(TEXT, statement);
        rec.put(DbMetrics.OPERATION, DbOperations.of(statement));
        rec.put(TEMPLATE_OPERATION, template.get());
        return rec;
    }

    private Map<String, Object> handlerQuery(Map<String, Object> rec) {
        rec.put(QUERY, dyn.field(rec.get(THIS), "query"));
        return rec;
    }

    /** The server of the handler's connection: {@code ResultCursorImpl} alone names its field differently. */
    private Map<String, Object> server(Map<String, Object> rec) {
        Object handler = rec.get(THIS);
        if (handler != null) {
            String field = CURSOR.equals(handler.getClass().getName()) ? "boltConnection" : "connection";
            Object address = dyn.call(dyn.field(handler, field), "serverAddress");
            rec.put(DbMetrics.SERVER, dyn.call(address, "host"));
            rec.put(PORT, dyn.call(address, "port"));
        }
        return rec;
    }

    /** What the outcome method of a handler says went wrong, if anything. */
    private static Map<String, Object> outcome(Map<String, Object> rec) {
        Object method = rec.get(METHOD);
        if ("onError".equals(method) || "onFailure".equals(method)) {
            rec.put(ERR, rec.get(ARG));
        } else if ("onIgnored".equals(method)) {
            rec.put(ERR, Boolean.TRUE);
            rec.put(Spy.ERROR_TYPE, IGNORED);
        }
        return rec;
    }

    /** The type of the exception in {@code ERR} and the status code the server gave it. */
    private Map<String, Object> failure(Map<String, Object> rec) {
        Object error = rec.get(ERR);
        if (error instanceof Throwable) {
            rec.put(Spy.ERROR_TYPE, error.getClass().getName());
            if (NEO4J_EXCEPTION.is(error)) {
                Object code = dyn.call(error, "code");
                if (!NO_CODE.equals(code)) {
                    rec.put(STATUS, code);
                }
            }
        }
        return rec;
    }
}
