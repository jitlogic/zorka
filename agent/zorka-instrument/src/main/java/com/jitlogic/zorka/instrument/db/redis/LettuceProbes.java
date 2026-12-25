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
package com.jitlogic.zorka.instrument.db.redis;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.AgentAttrs;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Probes of Lettuce 6.2 to 7.8. The sync, async and reactive APIs, Pub/Sub connections and Spring's
 * {@code LettuceConnection} all hand their commands to {@code dispatch} of a connection; the command handed to the
 * outermost one is the key of the command's {@code db} Async Span. Every wrapper's completion reaches that object, on
 * whatever thread it happens. A master/replica connection hands the command on to {@code dispatch} of a node's
 * connection, on another thread while that one connects: that begins no second Span.
 *
 * <ul>
 *   <li>{@code LETTUCE_CONNECT}: {@code RedisClient.connectStatefulAsync}: keeps host and port of the connection.</li>
 *   <li>{@code LETTUCE_DISPATCH}, {@code LETTUCE_DISPATCH_ALL}: {@code dispatch} of a command or a collection of
 *       them, at entry (the reply may arrive before it returns): begins the Spans with every attribute.</li>
 *   <li>{@code LETTUCE_COMPLETE}: {@code complete} and {@code cancel} of every command class. An error reply ends a
 *       command through {@code complete}, with the error in its output.</li>
 *   <li>{@code LETTUCE_COMPLETE_ERROR}: {@code completeExceptionally}, the client's own failures.</li>
 *   <li>{@code LETTUCE_CANCEL_REACTIVE}: {@code cancel} of a reactive subscription. It cancels only the inner
 *       command, which is no key: ends the Span of the wrapper that was dispatched.</li>
 * </ul>
 *
 * <p>The completion Probes have no guard: a completion may run inside another command's dispatch. Only the first end
 * of a command finds its Span, and only that one is counted. Everything needs the tracer.</p>
 */
final class LettuceProbes {

    private static final String CORE = "io.lettuce.core.";
    private static final String HANDLER = CORE + "RedisChannelHandler";
    private static final String COMMAND = CORE + "protocol.RedisCommand";

    /** Most connections whose server is kept. */
    private static final int MAX_CONNECTIONS = 10000;

    private static final String THIS = "THIS";
    private static final String ARG = "ARG";
    private static final String URI = "URI";
    private static final String ERR = "ERR";
    private static final String KEY = "KEY";
    private static final String METHOD = "METHOD";

    private static final TypeCheck STATEFUL = TypeCheck.of(CORE + "StatefulRedisConnectionImpl");
    private static final TypeCheck MASTER_REPLICA =
        TypeCheck.of(CORE + "masterreplica.StatefulRedisMasterReplicaConnectionImpl");
    private static final TypeCheck CLUSTER_PUBSUB =
        TypeCheck.of(CORE + "cluster.StatefulRedisClusterPubSubConnectionImpl");
    private static final TypeCheck TRACED = TypeCheck.of(CORE + "protocol.TracedCommand");
    private static final TypeCheck TRANSACTIONAL = TypeCheck.of(CORE + "protocol.TransactionalCommand");

    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final RedisCalls calls;
    private final boolean dtrace;
    private final SpyProcessor agentAttrs;
    private final WeakIdentityMap<Server> servers = new WeakIdentityMap<Server>(MAX_CONNECTIONS);

    private static final class Server {
        private final String host;
        private final int port;

        private Server(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

    LettuceProbes(ModuleContext ctx, TracerModule tm, RedisCalls calls) {
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.calls = calls;
        this.dtrace = tm.dtraceEnabled();
        this.agentAttrs = new AgentAttrs(spy, tracer, KEY, ctx.agentAttrs());
    }

    void register(ProbeGroup group) {
        group.add(connect(), dispatch(), dispatchAll(), complete(), completeError(), cancelReactive());
    }

    private SpyDefinition connect() {
        return spy.instrument("LETTUCE_CONNECT")
            // 7.x has a fifth argument, further arguments are allowed
            .include(spy.byMethod(0, CORE + "RedisClient", "connectStatefulAsync", null,
                CORE + "StatefulRedisConnectionImpl", CORE + "protocol.Endpoint", CORE + "RedisURI"))
            .onEnter(spy.fetchArg(ARG, 1), spy.fetchArg(URI, 3), connected());
    }

    private SpyDefinition dispatch() {
        return spy.instrument("LETTUCE_DISPATCH")
            .include(dispatchOf(COMMAND))
            .guard(RedisCalls.GUARD)
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ARG, 1), beginOne())
            .onError(spy.fetchError(ERR), failedOne());
    }

    private SpyDefinition dispatchAll() {
        return spy.instrument("LETTUCE_DISPATCH_ALL")
            .include(dispatchOf("java.util.Collection"))
            .guard(RedisCalls.GUARD)
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ARG, 1), beginAll())
            .onError(spy.fetchError(ERR), failedAll());
    }

    /** {@code dispatch} with one argument of this type, in the handler and its subclasses. */
    private SpyMatcher[] dispatchOf(String argType) {
        return new SpyMatcher[] {
            spy.byMethod(0, HANDLER, "dispatch", null, argType, Spy.SM_NOARGS),
            spy.bySuperclassAndMethod(0, HANDLER, "dispatch", null, argType, Spy.SM_NOARGS),
        };
    }

    private SpyDefinition complete() {
        return spy.instrument("LETTUCE_COMPLETE")
            .include(
                spy.byAnyInterfaceAndMethod(0, COMMAND, "complete", null, Spy.SM_NOARGS),
                spy.byAnyInterfaceAndMethod(0, COMMAND, "cancel", null, Spy.SM_NOARGS),
                spy.byAnyInterfaceAndMethod(0, COMMAND, "cancel", null, "boolean", Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.get(METHOD, ".CTX", "methodName"), completed());
    }

    private SpyDefinition completeError() {
        return spy.instrument("LETTUCE_COMPLETE_ERROR")
            .include(spy.byAnyInterfaceAndMethod(0, COMMAND, "completeExceptionally", null, "java.lang.Throwable",
                Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ERR, 1), failedCommand());
    }

    private SpyDefinition cancelReactive() {
        return spy.instrument("LETTUCE_CANCEL_REACTIVE")
            .include(spy.byMethod(0, CORE + "RedisPublisher$RedisSubscription", "cancel", null, Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0))
            // at return the command is done, so a hand-on at the same time begins no second Span
            .onReturn(cancelledSubscription());
    }

    private SpyProcessor cancelledSubscription() {
        return rec -> {
            end(dyn.field(rec.get(THIS), "subscriptionCommand"), null, null, null);
            return rec;
        };
    }

    private SpyProcessor connected() {
        return rec -> {
            RedisViews.RedisUri uri = dyn.as(RedisViews.RedisUri.class, rec.get(URI));
            String host = uri != null ? uri.getHost() : null;
            if (host != null && !host.isEmpty()) {
                servers.put(rec.get(ARG), new Server(host, uri.getPort()));
            }
            return rec;
        };
    }

    private SpyProcessor beginOne() {
        return rec -> {
            begin(rec.get(THIS), rec.get(ARG), rec);
            return rec;
        };
    }

    private SpyProcessor beginAll() {
        return rec -> {
            for (Object command : commands(rec.get(ARG))) {
                begin(rec.get(THIS), command, rec);
            }
            return rec;
        };
    }

    /** The commands of the application's collection; none for anything else, also one that cannot be read. */
    private static List<Object> commands(Object collection) {
        try {
            if (collection instanceof Collection) {
                return new ArrayList<Object>((Collection<?>) collection);
            }
        } catch (Throwable e) {
            // a collection of the application that throws
        }
        return Collections.emptyList();
    }

    private void begin(Object connection, Object command, Map<String, Object> rec) {
        // a command seen here again, handed on by a master/replica connection: a TracedCommand, the client's tracing
        // wrapper, and a TransactionalCommand, its wrapper of a command queued after MULTI, are made inside dispatch,
        // so it was dispatched before; a plain command is the one of the open Span, which must not take the attributes
        // of the node's connection
        if (command == null || TRACED.is(command) || TRANSACTIONAL.is(command)
            || tracer.asyncSpanGet(command, DbMetrics.OPERATION) != null) {
            return;
        }
        // a command cancelled or timed out before this hand-on: the client writes it no more, so nothing would end
        // the Span
        RedisViews.LettuceCommand view = dyn.as(RedisViews.LettuceCommand.class, command);
        if (view.isDone()) {
            return;
        }
        tracer.asyncSpanBegin(TraceTypes.DB, command);
        rec.put(KEY, command);
        agentAttrs.process(rec);
        tracer.asyncSpanAttr(command, DbMetrics.SYSTEM, DbSystems.REDIS);
        RedisViews.Keyword type = view.getType();
        tracer.asyncSpanAttr(command, DbMetrics.OPERATION, RedisCalls.operation(type != null ? type.name() : null));
        Server server = servers.get(connection);
        if (server != null) {
            tracer.asyncSpanAttr(command, DbMetrics.SERVER, server.host);
            tracer.asyncSpanAttr(command, RedisCalls.PORT, server.port);
        }
        // cluster and sentinel connections have no database. A master/replica connection has none of its own: its
        // nodes' connections have the database, the outer one says 0, or after a SELECT what only the master's
        // connection uses
        if (STATEFUL.is(connection) && !MASTER_REPLICA.is(connection) && !CLUSTER_PUBSUB.is(connection)) {
            Object db = dyn.field(dyn.field(connection, "state"), "db");
            if (db != null) {
                tracer.asyncSpanAttr(command, DbMetrics.NAMESPACE, db.toString());
            }
        }
        if (dtrace) {
            tracer.asyncSpanInject(command, Tracer.DFK_CLIENT, null, null);
        }
    }

    private SpyProcessor failedOne() {
        return rec -> {
            failed(rec.get(ARG), rec.get(ERR));
            return rec;
        };
    }

    private SpyProcessor failedAll() {
        return rec -> {
            for (Object command : commands(rec.get(ARG))) {
                failed(command, rec.get(ERR));
            }
            return rec;
        };
    }

    private SpyProcessor failedCommand() {
        return rec -> {
            failed(rec.get(THIS), rec.get(ERR));
            return rec;
        };
    }

    /** Ends a command with an exception. */
    private void failed(Object command, Object error) {
        if (error instanceof Throwable) {
            end(command, error, error.getClass().getName(), RedisCalls.replyCode((Throwable) error));
        } else {
            end(command, null, null, null);
        }
    }

    private SpyProcessor completed() {
        return rec -> {
            Object command = rec.get(THIS);
            // inner commands of wrappers are no keys and have nothing to say
            if (command == null || tracer.asyncSpanGet(command, DbMetrics.OPERATION) == null) {
                return rec;
            }
            RedisViews.Output output = "complete".equals(rec.get(METHOD))
                ? dyn.as(RedisViews.LettuceCommand.class, command).getOutput() : null;
            if (output != null && output.hasError()) {
                String reply = output.getError();
                // no exception object yet, and so no message to record
                end(command, Boolean.TRUE, errorClass(reply), RedisCalls.statusCode(reply));
            } else {
                end(command, null, null, null);
            }
            return rec;
        };
    }

    /** The class Lettuce makes of an error reply ({@code ExceptionFactory}). */
    private static String errorClass(String reply) {
        String name = "RedisCommandExecutionException";
        if (reply != null) {
            if (reply.startsWith("BUSY")) {
                name = "RedisBusyException";
            } else if (reply.startsWith("NOSCRIPT")) {
                name = "RedisNoScriptException";
            } else if (reply.startsWith("LOADING")) {
                name = "RedisLoadingException";
            } else if (reply.startsWith("READONLY")) {
                name = "RedisReadOnlyException";
            }
        }
        return CORE + name;
    }

    /** Ends the Async Span of a command and counts it; nothing when it has none, so a second end counts nothing. */
    private void end(Object command, Object error, String errorType, String statusCode) {
        Object operation = command != null ? tracer.asyncSpanGet(command, DbMetrics.OPERATION) : null;
        if (operation == null) {
            return;
        }
        Object namespace = tracer.asyncSpanGet(command, DbMetrics.NAMESPACE);
        Object server = tracer.asyncSpanGet(command, DbMetrics.SERVER);
        if (errorType != null) {
            tracer.asyncSpanAttr(command, RedisCalls.ERROR_TYPE, errorType);
        }
        if (statusCode != null) {
            tracer.asyncSpanAttr(command, RedisCalls.STATUS_CODE, statusCode);
        }
        long nanos = tracer.asyncSpanEnd(command, error);
        if (nanos >= 0) {
            calls.metric.record(nanos, errorType, DbSystems.REDIS, text(namespace), operation.toString(), null,
                text(server));
        }
    }

    private static String text(Object value) {
        return value != null ? value.toString() : null;
    }
}
