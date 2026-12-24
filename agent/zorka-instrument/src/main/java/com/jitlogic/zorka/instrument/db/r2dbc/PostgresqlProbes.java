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
package com.jitlogic.zorka.instrument.db.r2dbc;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.db.DbMetrics;

import java.util.Collection;
import java.util.Map;

import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.EXECUTION;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.INTERNAL;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.LINK;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.step;
import static com.jitlogic.zorka.instrument.db.r2dbc.R2dbcSpans.when;

/**
 * r2dbc-postgresql 1.0.2 to 1.1.3: a request is a {@code ReactorNettyClient$Conversation}, made when a publisher of
 * the driver is subscribed to; it is the key of the {@code db} Async Span.
 *
 * <p>Linking ({@link R2dbcSpans}): {@code execute()} first makes an {@code ExceptionFactory} that its whole pipeline
 * keeps. A statement without parameters makes its {@code FluxDiscardOnCancel} right there. One with parameters makes
 * it only when the result is consumed, one per binding, in {@code ExtendedFlowDelegate.runQuery}, which is given the
 * factory. The conversation is made inside {@code subscribe} of that Flux. Transaction control and the driver's own
 * queries use neither, so they get no Span.</p>
 *
 * <p>End, by the first of: {@code Conversation#complete}; {@code Conversation#onError} (connection lost); the factory
 * turning an error of the server into an exception (an error the driver recovers from, by preparing the statement
 * again, never gets there); {@code cancel} of the Flux's subscriber. The driver goes on reading after a cancel and
 * completes the conversation later. A statement with several bindings is one Span, keyed by the factory, from its first
 * conversation to the completion of its last.</p>
 */
final class PostgresqlProbes {

    private static final String PG = "io.r2dbc.postgresql.";
    private static final String FACTORY_CLASS = PG + "ExceptionFactory";
    private static final String FLUX_CLASS = PG + "util.FluxDiscardOnCancel";
    private static final String CONVERSATION = PG + "client.ReactorNettyClient$Conversation";

    private static final String THIS = "THIS";
    private static final String FACTORY = "FACTORY";
    private static final String SQL = "SQL";
    private static final String SUBSCRIBER = "SUBSCRIBER";
    private static final String MESSAGE = "MESSAGE";
    private static final String CAUSE = "CAUSE";

    private static final TypeCheck ERROR_RESPONSE = TypeCheck.of(PG + "message.backend.ErrorResponse");

    private final Spy spy;
    private final Dyn dyn;
    private final ProbeGroup group;
    private final R2dbcSpans spans;

    PostgresqlProbes(ModuleContext ctx, ProbeGroup group, R2dbcSpans spans) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.group = group;
        this.spans = spans;
    }

    void register() {
        spans.driver(new R2dbcDriver(PG + "PostgresqlConnection", "postgresql") {
            @Override
            void connection(Object connection, Map<String, Object> attrs) {
                Object config = dyn.field(dyn.field(connection, "resources"), "configuration");
                Object host = dyn.call(config, "getSingleHostConfiguration"); // null for several hosts
                put(attrs, DbMetrics.NAMESPACE, dyn.call(config, "getDatabase"));
                put(attrs, DbMetrics.SERVER, dyn.call(host, "getHost")); // null for a Unix socket
                if (attrs.containsKey(DbMetrics.SERVER)) {
                    put(attrs, R2dbcSpans.PORT, dyn.call(host, "getPort"));
                }
            }

            /** {@code add()} before the first {@code bind} makes the first binding, not a second one. */
            @Override
            void executing(Object statement, R2dbcSpans.Execution execution) {
                Object bindings = execution.isBatch() ? null : dyn.field(statement, "bindings");
                if (bindings instanceof Collection) {
                    execution.bindings(((Collection<?>) bindings).size());
                }
            }
        });
        ownStatements();
        link();
        beginAndEnd();
    }

    private static void put(Map<String, Object> attrs, String name, Object value) {
        if (value instanceof String || value instanceof Integer) {
            attrs.put(name, value);
        }
    }

    /** What the driver asks the server on a new connection, through its own {@code createStatement}. */
    private void ownStatements() {
        group.add(spy.instrument("R2DBC_PG_INTERNAL")
            .onEnter(step(rec -> spans.enter(rec, INTERNAL, Boolean.TRUE)))
            .onReturn(spans.leave(INTERNAL))
            .onError(spans.leave(INTERNAL))
            .include(
                spy.byMethod(0, PG + "PostgresqlConnectionFactory", "getIsolationLevel", null),
                spy.byMethod(0, PG + "codec.BuiltinDynamicCodecs", "createQuery", null),
                spy.byMethod(0, PG + "codec.PostgresTypes", "~lookupType|lookupTypes", null)));
    }

    private void link() {
        group.add(
            spy.instrument("R2DBC_PG_FACTORY")
                .onReturn(spy.fetchArg(SQL, 0), spy.fetchRetVal(FACTORY), step(rec ->
                    spans.owned(rec.get(FACTORY), rec.get(SQL) instanceof String ? (String) rec.get(SQL) : null)))
                .include(spy.byMethod(0, FACTORY_CLASS, "withSql", null, "String", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_PG_QUERY")
                .onEnter(spy.fetchArg(FACTORY, 1), step(this::query))
                .onReturn(spans.leave(EXECUTION))
                .onError(spans.leave(EXECUTION))
                .include(spy.byMethod(0, PG + "ExtendedFlowDelegate", "runQuery", null, PG + "ConnectionResources",
                    FACTORY_CLASS)),

            spy.instrument("R2DBC_PG_FLUX")
                .onReturn(spy.fetchArg(THIS, 0), step(rec -> spans.assembled(rec.get(THIS))))
                .include(spy.byMethod(0, FLUX_CLASS, "<init>", null)),

            spy.instrument("R2DBC_PG_SUBSCRIBE")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(SUBSCRIBER, 1), step(rec ->
                    spans.subscribe(rec, rec.get(THIS), rec.get(SUBSCRIBER))))
                .onReturn(spans.leave(LINK))
                .onError(spans.leave(LINK))
                .include(spy.byMethod(0, FLUX_CLASS, "subscribe", "void", "reactor.core.CoreSubscriber",
                    Spy.SM_NOARGS)));
    }

    private void beginAndEnd() {
        group.add(
            // the constructor itself, not the synthetic one the compiler adds for the outer class
            spy.instrument("R2DBC_PG_BEGIN")
                .onReturn(spy.fetchArg(THIS, 0), when(rec -> spans.request(rec, rec.get(THIS))), spans.begin(),
                    step(rec -> spans.opened()))
                .include(spy.byMethod(0, CONVERSATION, "<init>", null, "java.util.function.Predicate",
                    "reactor.core.publisher.FluxSink", Spy.SM_NOARGS)),

            spy.instrument("R2DBC_PG_COMPLETE")
                .onEnter(spy.fetchArg(THIS, 0), when(rec -> spans.completed(rec, rec.get(THIS))), spans.end())
                .include(spy.byMethod(0, CONVERSATION, "complete", "void")),

            spy.instrument("R2DBC_PG_CANCEL")
                .onEnter(spy.fetchArg(THIS, 0), when(rec ->
                    spans.cancelled(rec, dyn.field(rec.get(THIS), "actual"))), spans.end())
                .include(spy.byMethod(0, FLUX_CLASS + "$FluxDiscardOnCancelSubscriber", "cancel", "void",
                    Spy.SM_NOARGS)),

            spy.instrument("R2DBC_PG_IO_ERROR")
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(CAUSE, 1), when(this::connectionLost), spans.end())
                .include(spy.byMethod(0, CONVERSATION, "onError", "void", "Throwable", Spy.SM_NOARGS)),

            // called for every message of an extended query, so for every row: the first check has to be cheap
            spy.instrument("R2DBC_PG_ERROR")
                .onEnter(spy.fetchArg(FACTORY, 0), spy.fetchArg(MESSAGE, 1), when(rec ->
                    ERROR_RESPONSE.is(rec.get(MESSAGE)) && serverError(rec, code(rec.get(MESSAGE)))), spans.end())
                .include(spy.byMethod(0, FACTORY_CLASS, "handleErrorResponse", "void",
                    PG + "message.backend.BackendMessage", "reactor.core.publisher.SynchronousSink", Spy.SM_NOARGS)),

            // the way of Result.flatMap and Result.filter
            spy.instrument("R2DBC_PG_ERROR_SEGMENT")
                .onEnter(spy.fetchArg(FACTORY, 0), spy.fetchArg(MESSAGE, 1), when(rec ->
                    serverError(rec, dyn.call(rec.get(MESSAGE), "getCode"))), spans.end())
                .include(spy.byMethod(0, FACTORY_CLASS, "createException", null, PG + "api.ErrorDetails",
                    Spy.SM_NOARGS)));
    }

    private void query(Map<String, Object> rec) {
        R2dbcSpans.Execution execution = spans.execution(rec.get(FACTORY));
        if (execution != null && spans.frame().execution == null) {
            execution.requestPerBinding(); // not inside execute(): called when a binding's result is consumed
        }
        spans.enter(rec, EXECUTION, execution);
    }

    private boolean connectionLost(Map<String, Object> rec) {
        if (!spans.failed(rec, rec.get(THIS))) {
            return false;
        }
        Object cause = rec.get(CAUSE);
        R2dbcSpans.error(rec, cause instanceof Throwable ? (Throwable) cause : null);
        return true;
    }

    private boolean serverError(Map<String, Object> rec, Object code) {
        if (!spans.ended(rec, spans.lastLink(rec.get(FACTORY)), R2dbcSpans.ERROR)) {
            return false;
        }
        R2dbcSpans.error(rec, code);
        return true;
    }

    /** The SQLSTATE of an {@code ErrorResponse}, or null. */
    private Object code(Object response) {
        for (Object field : dyn.each(dyn.call(response, "getFields"))) {
            if ("CODE".equals(dyn.call(dyn.call(field, "getType"), "name"))) {
                return dyn.call(field, "getValue");
            }
        }
        return null;
    }
}
