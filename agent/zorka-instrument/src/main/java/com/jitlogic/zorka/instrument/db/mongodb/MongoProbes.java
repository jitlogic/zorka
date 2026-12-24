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
package com.jitlogic.zorka.instrument.db.mongodb;

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Probes of the MongoDB driver core 4.8 to 5.13 and Spring Data MongoDB 4.0 to 5.2 (group {@code mongodb}).
 *
 * <ul>
 *   <li>{@code MONGO_CMD}: a command of the sync driver, which runs on the calling thread from encoding to decoding: a
 *       {@code db} Span and a record of {@code db.client.operation.duration} around it.</li>
 *   <li>{@code MONGO_CMD_ASYNC}: a command of the reactive driver, on the thread that sends it: keeps the command for
 *       the event sender made inside this call. Senders made elsewhere (sync commands, streamed replies) find
 *       none.</li>
 *   <li>{@code MONGO_CMD_ASYNC_BEGIN}: the driver makes one event sender per command, with or without a listener. It is
 *       the key of the command's Async Span, which begins when it is made.</li>
 *   <li>{@code MONGO_CMD_ASYNC_END}, {@code MONGO_CMD_ASYNC_ERROR}: the end methods of the sender, at entry, so that
 *       listeners of the application are not timed: the end of the Span and its record of the metric. Only the first
 *       end of a sender finds the Span and counts.</li>
 *   <li>{@code MONGO_POOL_HANDOFF}, {@code MONGO_POOL_HANDOFF_OPEN}, {@code MONGO_POOL_RESUME}: the way of a reactive
 *       command from the thread that subscribes to the one that sends it. A checkout is a {@code Task}, made by the
 *       subscriber and run by the pool's worker, which sends the command itself when the connection is open. A new
 *       connection is opened first, and an I/O thread sends the command after the {@code Task} is done; the
 *       {@code PooledConnection}, new for every checkout, carries the Span there. Each hand-off is resumed once.</li>
 *   <li>{@code MONGO_POOL}, {@code MONGO_POOL_TIMEOUT}: gauges of each connection pool, named {@code host:port}, and
 *       the count of checkouts that waited too long.</li>
 *   <li>{@code MONGO_TEMPLATE}: the methods of {@code MongoOperations} (outermost, guard {@value #GUARD_TEMPLATE}):
 *       keeps the method name for the commands sent on this thread until it returns.</li>
 *   <li>{@code MONGO_CHANGE_EVENT}: a {@code db} Span around the listener of a change stream or tailable cursor, one
 *       per event. The task swallows what the listener throws, so it never has an error.</li>
 * </ul>
 *
 * <p>Without the tracer the sync command's metric and the pool metrics are left: the duration of an async command is
 * that of its Span.</p>
 *
 * <p>Record fields: {@code THIS}, {@code MSG} (the {@code CommandMessage}, or the message of a change event),
 * {@code ERR}, and each attribute and metric label in the field of its name.</p>
 */
final class MongoProbes {

    static final String GUARD_COMMAND = "mongodb.command";

    static final String GUARD_TEMPLATE = "mongodb.template";

    private static final String INTERNAL = "com.mongodb.internal.connection.";
    private static final String CONNECTION = INTERNAL + "InternalStreamConnection";
    private static final String[] SENDERS = {
        INTERNAL + "NoOpCommandEventSender", INTERNAL + "LoggingCommandEventSender"};
    private static final String POOL = INTERNAL + "DefaultConnectionPool";
    private static final String POOL_TASK = POOL + "$Task";
    private static final String POOLED_CONNECTION = POOL + "$PooledConnection";

    private static final String SPRING = "org.springframework.data.mongodb.core.";
    /** Every template method but getters; the first letter keeps constructors out. */
    private static final String TEMPLATE_METHODS = "~(?!get|is)[a-zA-Z].*";

    private static final String TEMPLATE_OPERATION = "spring.data.operation";
    private static final String PORT = "server.port";
    private static final String ERROR_TYPE = "error.type";
    private static final String STATUS_CODE = "db.response.status_code";

    /** The attributes of a command known when it is sent. */
    private static final String[] COMMAND_ATTRS = {
        DbMetrics.SYSTEM, DbMetrics.OPERATION, DbMetrics.COLLECTION, DbMetrics.NAMESPACE, DbMetrics.SERVER, PORT,
        TEMPLATE_OPERATION};

    private static final String THIS = "THIS";
    private static final String MSG = "MSG";
    private static final String ERR = "ERR";
    private static final String OUTER = "OUTER";

    private static final TypeCheck MONGO_EXCEPTION = TypeCheck.of("com.mongodb.MongoException");
    private static final TypeCheck CHANGE_STREAM = TypeCheck.of(SPRING + "messaging.ChangeStreamTask");
    private static final TypeCheck TAILABLE_CURSOR = TypeCheck.of(SPRING + "messaging.TailableCursorTask");

    private final ModuleContext ctx;
    private final ProbeGroup group;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;
    private final TracerModule tm;
    private final DbMetrics.Operations metric;
    private final MongoCommands commands;

    /** The async command being sent on this thread, until its event sender is made. */
    private final ThreadLocal<MongoCommands.Command> sending = new ThreadLocal<MongoCommands.Command>();

    /** The outermost template method running on this thread. */
    private final ThreadLocal<String> template = new ThreadLocal<String>();

    MongoProbes(ModuleContext ctx, ProbeGroup group) {
        this.ctx = ctx;
        this.group = group;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
        this.tm = ctx.require(TracerModule.class);
        this.metric = DbMetrics.operations(group.metrics());
        this.commands = new MongoCommands(dyn);
    }

    void register() {
        DbMetrics.PoolGauges gauges = DbMetrics.poolGauges(group.metrics())
            .used("pool", "inUseCount").idle("pool", "availableCount").max("settings", "maxSize");
        group.add(
            command(),

            spy.instrument("MONGO_POOL")
                .include(spy.byMethod(0, POOL, "<init>", null))
                .onReturn(spy.fetchArg(THIS, 0), poolName(), gauges.trackState(spy, THIS, DbMetrics.POOL)),

            spy.instrument("MONGO_POOL_TIMEOUT")
                .include(spy.byMethod(0, POOL, "createTimeoutException", null))
                .onReturn(spy.fetchArg(THIS, 0), poolName(),
                    spy.count(DbMetrics.poolTimeouts(group.metrics()), DbMetrics.POOL)));

        if (!tm.traceEnabled()) {
            ctx.log().info("MongoDB: reactive commands need the tracer (tracer = yes) and are not counted.");
            return;
        }
        addReactive();
        addSpringData();
    }

    private void addReactive() {
        List<SpyDefArg> begin = new ArrayList<SpyDefArg>(Arrays.asList(
            spy.fetchArg(THIS, 0), sentCommand(), tracer.asyncBegin(TraceTypes.DB, THIS),
            new AgentAttrs(spy, tracer, THIS, ctx.agentAttrs())));
        for (String name : COMMAND_ATTRS) {
            begin.add(asyncAttr(name));
        }
        if (tm.dtraceEnabled()) {
            begin.add(tracer.asyncInject(THIS, Tracer.DFK_CLIENT, null, null));
        }
        group.add(
            spy.instrument("MONGO_CMD_ASYNC")
                .include(spy.byMethod(Spy.AC_PUBLIC, CONNECTION, "sendAndReceiveAsync", null))
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1), enterAsync())
                .onReturn(leaveAsync())
                .onError(leaveAsync()),

            spy.instrument("MONGO_CMD_ASYNC_BEGIN")
                .include(spy.byMethod(0, SENDERS[0], "<init>", null), spy.byMethod(0, SENDERS[1], "<init>", null))
                .onReturn(begin.toArray(new SpyDefArg[0])),

            // public: the logging sender has a private sendSucceededEvent, which its public ones call
            spy.instrument("MONGO_CMD_ASYNC_END")
                .include(senders("sendSucceededEvent"))
                .include(senders("sendSucceededEventForOneWayCommand"))
                .onEnter(spy.fetchArg(THIS, 0), end()),

            spy.instrument("MONGO_CMD_ASYNC_ERROR")
                .include(senders("sendFailedEvent"))
                .onEnter(spy.fetchArg(THIS, 0), spy.fetchArg(ERR, 1), errorFields(),
                    asyncAttr(ERROR_TYPE), asyncAttr(STATUS_CODE), end()),

            spy.instrument("MONGO_POOL_HANDOFF")
                .include(spy.byMethod(0, POOL_TASK, "<init>", null))
                .onReturn(spy.fetchArg(THIS, 0), tracer.handOff(THIS)),

            spy.instrument("MONGO_POOL_HANDOFF_OPEN")
                .include(spy.byMethod(Spy.AC_PUBLIC, POOLED_CONNECTION, "openAsync", "void"))
                .onEnter(spy.fetchArg(THIS, 0), tracer.handOff(THIS)),

            spy.instrument("MONGO_POOL_RESUME")
                .include(spy.byMethod(0, POOL_TASK, "execute", "void", Spy.SM_NOARGS),
                    spy.byMethod(Spy.AC_PUBLIC, POOLED_CONNECTION, "sendAndReceiveAsync", "void"))
                .onEnter(spy.fetchArg(THIS, 0), tracer.resume(THIS, TraceTypes.ASYNC, "async.queue.wait", true)));
    }

    private void addSpringData() {
        List<SpyDefArg> event = new ArrayList<SpyDefArg>(Arrays.asList(
            spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1), changeEvent(),
            tracer.begin(TraceTypes.DB, tm.minTraceTime()), tracer.formatAttrs(ctx.agentAttrs())));
        if (tm.dtraceEnabled()) {
            event.add(tracer.injectContext(Tracer.DFK_COMPONENT, null, null));
        }
        for (String name : new String[] {
            DbMetrics.SYSTEM, DbMetrics.OPERATION, DbMetrics.NAMESPACE, DbMetrics.COLLECTION}) {
            event.add(tracer.attr(name, name));
        }
        group.add(
            spy.instrument("MONGO_TEMPLATE")
                .include(spy.byAnyInterfaceAndMethod(SPRING + "MongoOperations", TEMPLATE_METHODS))
                .guard(GUARD_TEMPLATE)
                .onEnter(spy.get(TEMPLATE_OPERATION, ".CTX", "methodName"), enterTemplate())
                .onReturn(leaveTemplate())
                .onError(leaveTemplate()),

            spy.instrument("MONGO_CHANGE_EVENT")
                .include(spy.byMethod(0, SPRING + "messaging.CursorReadingTask", "emitMessage", "void"))
                .onEnter(event.toArray(new SpyDefArg[0])));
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

    /** Operation by the task in {@code THIS}, database and collection by the properties of its message. */
    private SpyProcessor changeEvent() {
        return rec -> {
            Object task = rec.get(THIS);
            Object properties = dyn.call(rec.get(MSG), "getProperties");
            rec.put(DbMetrics.SYSTEM, DbSystems.MONGODB);
            rec.put(DbMetrics.OPERATION, CHANGE_STREAM.is(task) ? "changeStream"
                : TAILABLE_CURSOR.is(task) ? "tailableCursor" : null);
            rec.put(DbMetrics.NAMESPACE, dyn.call(properties, "getDatabaseName"));
            rec.put(DbMetrics.COLLECTION, dyn.call(properties, "getCollectionName"));
            return rec;
        };
    }

    /** {@code host:port} of the pool in {@code THIS}. */
    private SpyProcessor poolName() {
        return rec -> {
            Object address = commands.address(rec.get(THIS));
            rec.put(DbMetrics.POOL, address != null ? commands.host(address) + ":" + commands.port(address) : null);
            return rec;
        };
    }

    private SpyMatcher[] senders(String method) {
        return new SpyMatcher[] {
            spy.byMethod(Spy.AC_PUBLIC, SENDERS[0], method, "void"),
            spy.byMethod(Spy.AC_PUBLIC, SENDERS[1], method, "void")};
    }

    private SpyDefinition command() {
        List<SpyDefArg> enter = new ArrayList<SpyDefArg>(Arrays.asList(
            spy.fetchArg(THIS, 0), spy.fetchArg(MSG, 1), syncCommand()));
        List<SpyDefArg> error = new ArrayList<SpyDefArg>(Arrays.asList(spy.fetchError(ERR), errorFields()));
        if (tm.traceEnabled()) {
            enter.add(tracer.begin(TraceTypes.DB, tm.minTraceTime()));
            enter.add(tracer.formatAttrs(ctx.agentAttrs()));
            if (tm.dtraceEnabled()) {
                enter.add(tracer.injectContext(Tracer.DFK_CLIENT, null, null));
            }
            for (String name : COMMAND_ATTRS) {
                enter.add(tracer.attr(name, name));
            }
            error.add(tracer.flags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK));
            error.add(tracer.attr(ERROR_TYPE, ERROR_TYPE));
            error.add(tracer.attr(STATUS_CODE, STATUS_CODE));
        }
        return spy.instrument("MONGO_CMD")
            .include(spy.byMethod(Spy.AC_PUBLIC, CONNECTION, "sendAndReceive", null))
            .guard(GUARD_COMMAND)
            .onEnter(enter.toArray(new SpyDefArg[0]))
            .onError(error.toArray(new SpyDefArg[0]))
            .onSubmit(metric.stats(spy, "T"));
    }

    /**
     * The first processor of a sync command: drops the record, and so the whole call, of one that is not traced. It
     * first takes away an async command that failed before its sender was made: the driver runs the callback inside
     * {@code sendAndReceiveAsync}, and the sender of a sync command sent there is not that command's.
     */
    private SpyProcessor syncCommand() {
        return rec -> {
            sending.remove();
            MongoCommands.Command c = commands.read(rec.get(MSG), rec.get(THIS));
            return c != null ? describe(c, rec) : null;
        };
    }

    /**
     * Never drops the record: the exit has to run, to put back what this entry replaced. A command that is not traced
     * leaves the thread without one.
     */
    private SpyProcessor enterAsync() {
        return rec -> {
            rec.put(OUTER, sending.get());
            set(commands.read(rec.get(MSG), rec.get(THIS)));
            return rec;
        };
    }

    private SpyProcessor leaveAsync() {
        return rec -> {
            set((MongoCommands.Command) rec.get(OUTER));
            return rec;
        };
    }

    private void set(MongoCommands.Command command) {
        if (command != null) {
            sending.set(command);
        } else {
            sending.remove();
        }
    }

    /** Takes the command this sender is made for; drops the record when there is none. */
    private SpyProcessor sentCommand() {
        return rec -> {
            MongoCommands.Command c = sending.get();
            sending.remove();
            return c != null ? describe(c, rec) : null;
        };
    }

    /** Copies the record field named as an attribute onto the Async Span of {@code THIS}. */
    private SpyProcessor asyncAttr(String name) {
        return tracer.asyncAttr(THIS, name, name);
    }

    /** The end of the Async Span of {@code THIS}, with the error in {@code ERR}, and its record of the metric. */
    private SpyProcessor end() {
        return spy.subchain(
            label(DbMetrics.SYSTEM), label(DbMetrics.NAMESPACE), label(DbMetrics.OPERATION),
            label(DbMetrics.COLLECTION), label(DbMetrics.SERVER),
            tracer.asyncEnd(THIS, ERR),
            metric.stats(spy, Tracer.ASYNC_DURATION));
    }

    private SpyProcessor label(String name) {
        return tracer.asyncGet(THIS, name, name);
    }

    private Map<String, Object> describe(MongoCommands.Command c, Map<String, Object> rec) {
        rec.put(DbMetrics.SYSTEM, DbSystems.MONGODB);
        rec.put(DbMetrics.OPERATION, c.operation);
        rec.put(DbMetrics.COLLECTION, c.collection);
        rec.put(DbMetrics.NAMESPACE, c.namespace);
        rec.put(DbMetrics.SERVER, c.host);
        rec.put(PORT, c.port);
        rec.put(TEMPLATE_OPERATION, template.get());
        return rec;
    }

    /** The class of the error in {@code ERR} and the code the server gave it. */
    private SpyProcessor errorFields() {
        return rec -> {
            Object err = rec.get(ERR);
            if (err != null) {
                String type = err.getClass().getName();
                rec.put(ERROR_TYPE, type);
                rec.put(Spy.ERROR_TYPE, type);
                Object code = MONGO_EXCEPTION.is(err) ? dyn.call(err, "getCode") : null;
                if (code instanceof Integer && (Integer) code > 0) {
                    rec.put(STATUS_CODE, code);
                }
            }
            return rec;
        };
    }
}
