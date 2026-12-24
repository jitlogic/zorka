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
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbSystems;
import com.jitlogic.zorka.instrument.http.HandlerNames;

import java.lang.reflect.Method;

/**
 * Probes of the message listeners of Spring Data Redis 3.0 to 4.2: a {@code db} Span per message that a listener
 * container hands to a pub/sub listener or to a stream listener, on the listener's thread.
 *
 * <p>The Probes only observe. The message, the record, the channel, the pattern and the stream key are not fetched, and
 * no method that an application class can override is called: the members of adapters are read as fields. Messages of
 * channel and pattern subscriptions have the same operation name, because the container hands a listener the channel
 * where there is no pattern.</p>
 */
final class RedisListenerProbes {

    /** Re-entry guard of the listener Probes: a listener that delegates to another one is one Span. */
    static final String GUARD = "redis.listener";

    static final String FUNCTION = "code.function.name";
    static final String MESSAGE = "pubsub.message";
    static final String STREAM_MESSAGE = "stream.message";

    private static final String DATA_REDIS = "org.springframework.data.redis.";
    private static final String CONTAINER = DATA_REDIS + "listener.RedisMessageListenerContainer";
    private static final String ADAPTER = DATA_REDIS + "listener.adapter.MessageListenerAdapter";
    private static final String LISTENER = DATA_REDIS + "connection.MessageListener";
    private static final String STREAM_LISTENER = DATA_REDIS + "stream.StreamListener";
    private static final String WRAPPER = DATA_REDIS + "listener.adapter.RedisListenerExecutionFailedException";

    private static final TypeCheck IS_LISTENER = TypeCheck.of(LISTENER);
    private static final TypeCheck IS_ADAPTER = TypeCheck.of(ADAPTER);
    private static final TypeCheck IS_METHOD_ADAPTER =
        TypeCheck.of(DATA_REDIS + "listener.adapter.HandlerMethodMessageListenerAdapter");
    private static final TypeCheck IS_WRAPPER = TypeCheck.of(WRAPPER);

    private static final String ERR = "ERR";
    private static final String ON_MESSAGE = "onMessage";

    /**
     * TRUE while a pub/sub listener Span is open on the thread, else unset. An adapter that the application calls by
     * itself must not mark the Span around it.
     */
    private final ThreadLocal<Boolean> open = new ThreadLocal<Boolean>();

    private final ModuleContext ctx;
    private final TracerModule tm;
    private final Spy spy;
    private final Tracer tracer;
    private final Dyn dyn;

    RedisListenerProbes(ModuleContext ctx, TracerModule tm) {
        this.ctx = ctx;
        this.tm = tm;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.dyn = ctx.dyn();
    }

    void register(ProbeGroup group) {
        SpyProcessor closed = closed();
        group.add(
            listener("REDIS_PUBSUB_LISTENER", 1, MESSAGE)
                .onEnter(opened())
                .onReturn(closed)
                .onError(closed)
                .include(spy.byMethod(0, CONTAINER, "processMessage", "void", LISTENER,
                    DATA_REDIS + "connection.Message", "byte[]", Spy.SM_NOARGS)),
            listener("REDIS_STREAM_LISTENER", 0, STREAM_MESSAGE)
                .onError(spy.fetchError(ERR), errorType(), tracer.attr(RedisCalls.ERROR_TYPE, RedisCalls.ERROR_TYPE),
                    tracer.markError())
                // the exact type takes the method Spring calls, the bridge of a listener of MapRecord or ObjectRecord
                .include(spy.byAnyInterfaceAndMethod(Spy.AC_PUBLIC, STREAM_LISTENER, ON_MESSAGE, "void",
                    DATA_REDIS + "connection.stream.Record", Spy.SM_NOARGS)),
            spy.instance("REDIS_PUBSUB_ERROR")
                .onEnter(spy.fetchArg(ERR, 1), ifOpen(), errorType(),
                    tracer.attr(RedisCalls.ERROR_TYPE, RedisCalls.ERROR_TYPE), tracer.markError())
                .include(handler(CONTAINER), handler(ADAPTER)));
    }

    private SpyMatcher handler(String type) {
        return spy.byMethod(0, type, "handleListenerException", "void", "java.lang.Throwable", Spy.SM_NOARGS);
    }

    /** The guard and the Span of a listener call; {@code arg} is the argument that holds the listener. */
    private SpyDefinition listener(String name, int arg, String operation) {
        SpyDefinition ret = spy.instance(name).guard(GUARD).onEnter(
            spy.fetchArg(FUNCTION, arg), named(),
            tracer.begin(TraceTypes.DB, tm.minTraceTime()),
            tracer.formatAttrs(ctx.agentAttrs(), DbMetrics.SYSTEM, DbSystems.REDIS, DbMetrics.OPERATION, operation),
            tracer.attr(FUNCTION, FUNCTION));
        return tm.dtraceEnabled()
            ? ret.onEnter(tracer.dtraceInput(tm.dtraceInputFlags(), Tracer.DFK_CONSUMER)) : ret;
    }

    /** Replaces the listener in the record by its name. */
    private SpyProcessor named() {
        return rec -> {
            rec.put(FUNCTION, function(rec.get(FUNCTION)));
            return rec;
        };
    }

    private SpyProcessor opened() {
        return rec -> {
            open.set(Boolean.TRUE);
            return rec;
        };
    }

    private SpyProcessor closed() {
        return rec -> {
            open.remove();
            return rec;
        };
    }

    private SpyProcessor ifOpen() {
        return rec -> {
            if (open.get() != null) {
                return rec;
            }
            open.remove(); // get() left an entry of the thread
            return null;
        };
    }

    /** The class of the error, or of what the application's method threw when it is Spring's wrapper of that. */
    private SpyProcessor errorType() {
        return rec -> {
            Object err = rec.get(ERR);
            if (err instanceof Throwable) {
                Throwable cause = WRAPPER.equals(err.getClass().getName()) ? ((Throwable) err).getCause() : null;
                rec.put(RedisCalls.ERROR_TYPE, (cause != null ? cause : err).getClass().getName());
            }
            return rec;
        };
    }

    /** True for the wrapper of an adapter's listener error, whose message can hold the payload and the channel. */
    static boolean isListenerWrapper(Throwable t) {
        return IS_WRAPPER.is(t);
    }

    /** @return {@code <class>.<method>} that handles the messages of a listener; null without a listener */
    private String function(Object listener) {
        if (listener == null) {
            return null;
        }
        if (IS_METHOD_ADAPTER.is(listener)) {
            Object handler = dyn.field(listener, "handlerMethod");
            Object type = dyn.field(handler, "beanType");
            Object method = dyn.field(handler, "method");
            if (type instanceof Class && method instanceof Method) {
                return HandlerNames.of((Class<?>) type, (Method) method);
            }
        } else if (IS_ADAPTER.is(listener)) {
            Object delegate = dyn.field(listener, "delegate");
            if (delegate != null && delegate != listener && IS_LISTENER.is(delegate)) {
                return of(delegate, ON_MESSAGE);
            }
            Object method = dyn.field(listener, "defaultListenerMethod");
            if (delegate != null && method instanceof String) {
                return of(delegate, (String) method);
            }
        }
        return of(listener, ON_MESSAGE);
    }

    /** The class name without what the JVM or CGLIB adds to it for a lambda or a proxy. */
    private static String of(Object obj, String method) {
        String name = obj.getClass().getName();
        int generated = name.indexOf("$$");
        return (generated > 0 ? name.substring(0, generated) : name) + "." + method;
    }
}
