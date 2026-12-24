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

import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefArg;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.api.TraceTypes;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.agent.TracerModule;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;
import com.jitlogic.zorka.instrument.db.DbSystems;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the Probes of both clients share: the metric {@code db.client.operation.duration}, the rules of the values
 * taken from a client ({@code db.operation.name}, {@code db.response.status_code}) and the chain of a synchronous
 * {@code db} Span ({@link #sync}).
 */
final class RedisCalls {

    /** Re-entry guard of the command Probes of both clients. */
    static final String GUARD = "redis";
    /** Re-entry guard of the pipeline Probes: the commands inside a pipeline are not inner calls of it. */
    static final String PIPELINE_GUARD = "redis.pipeline";

    static final String STATUS_CODE = "db.response.status_code";
    static final String ERROR_TYPE = "error.type";
    static final String PORT = "server.port";
    static final String BATCH_SIZE = "db.operation.batch.size";

    private static final String ERR = "ERR";

    /** Longer names are no command names. */
    private static final int MAX_OPERATION = 64;

    private static final TypeCheck LETTUCE_REPLY = TypeCheck.of("io.lettuce.core.RedisCommandExecutionException");
    private static final TypeCheck JEDIS_REPLY = TypeCheck.of("redis.clients.jedis.exceptions.JedisDataException");

    final DbMetrics.Operations metric;

    private final ModuleContext ctx;
    private final Spy spy;
    private final Tracer tracer;
    private final boolean traced;
    private final boolean dtrace;
    private final long traceTime;

    RedisCalls(ModuleContext ctx, TracerModule tm, Metrics metrics) {
        this.ctx = ctx;
        this.spy = ctx.spy();
        this.tracer = ctx.tracer();
        this.traced = tm.traceEnabled();
        this.dtrace = traced && tm.dtraceEnabled();
        this.traceTime = traced ? tm.minTraceTime() : 0;
        this.metric = DbMetrics.operations(metrics);
    }

    /**
     * A synchronous {@code db} Span and a metric record around the outermost call of the guard on a thread; without
     * the tracer, the record alone. The caller adds the matchers.
     *
     * @param read probes and processors that fill the record fields of the call: {@link DbMetrics#OPERATION},
     *             {@link DbMetrics#SERVER}, {@link #PORT} and {@link #BATCH_SIZE}, each optional but the first
     */
    SpyDefinition sync(String name, String guard, SpyDefArg... read) {
        List<SpyDefArg> enter = new ArrayList<SpyDefArg>(Arrays.asList(read));
        enter.add(spy.put(DbMetrics.SYSTEM, DbSystems.REDIS));
        if (traced) {
            enter.add(tracer.begin(TraceTypes.DB, traceTime));
            if (dtrace) {
                enter.add(tracer.injectContext(Tracer.DFK_CLIENT, null, null));
            }
            enter.add(tracer.formatAttrs(ctx.agentAttrs(), DbMetrics.SYSTEM, DbSystems.REDIS));
            enter.add(tracer.attr(DbMetrics.OPERATION, DbMetrics.OPERATION));
            enter.add(tracer.attr(DbMetrics.SERVER, DbMetrics.SERVER));
            enter.add(tracer.attr(PORT, PORT));
            enter.add(tracer.attr(BATCH_SIZE, BATCH_SIZE));
        }
        return spy.instrument(name)
            .guard(guard)
            .onEnter(enter.toArray(new SpyDefArg[0]))
            .onError(spy.fetchError(ERR), thrown())
            .onSubmit(metric.stats(spy, "T"));
    }

    /** The class of a thrown error and the status code of an error reply, on the record and the Span. */
    private SpyProcessor thrown() {
        return rec -> {
            Object err = rec.get(ERR);
            if (traced) {
                tracer.newFlags(Tracer.SUBMIT_TRACE | Tracer.ERROR_MARK);
            }
            if (err instanceof Throwable) {
                String type = err.getClass().getName();
                rec.put(Spy.ERROR_TYPE, type);
                if (traced) {
                    tracer.newAttr(ERROR_TYPE, type);
                    String code = replyCode((Throwable) err);
                    if (code != null) {
                        tracer.newAttr(STATUS_CODE, code);
                    }
                }
            }
            return rec;
        };
    }

    /** @return the size of an application's collection; -1 for anything else, also one that cannot say */
    static int size(Object collection) {
        try {
            return collection instanceof Collection ? ((Collection<?>) collection).size() : -1;
        } catch (Throwable e) {
            return -1;
        }
    }

    /** Puts the batch size of a pipeline on the record; a width below 2 is no batch. */
    static void batchSize(Map<String, Object> rec, int width) {
        if (width >= 2) {
            rec.put(BATCH_SIZE, width);
        }
    }

    /** True for the exception a client makes of an error reply, whose message is the reply text. */
    static boolean isErrorReply(Throwable t) {
        return LETTUCE_REPLY.is(t) || JEDIS_REPLY.is(t);
    }

    /** @return the status code of an error reply's exception; null for any other exception. Never throws. */
    static String replyCode(Throwable t) {
        if (!isErrorReply(t)) {
            return null;
        }
        try {
            return statusCode(t.getMessage());
        } catch (Throwable e) {
            return null;
        }
    }

    /** @return the leading {@code [A-Z]+} word of an error reply, ended by a space or the end; else null */
    static String statusCode(String reply) {
        if (reply == null) {
            return null;
        }
        int end = 0;
        while (end < reply.length() && reply.charAt(end) >= 'A' && reply.charAt(end) <= 'Z') {
            end++;
        }
        return end > 0 && (end == reply.length() || reply.charAt(end) == ' ') ? reply.substring(0, end) : null;
    }

    /** @return the command name in upper case, or {@link DbOperations#OTHER} when it does not look like one */
    static String operation(Object name) {
        if (!(name instanceof String)) {
            return DbOperations.OTHER;
        }
        String op = (String) name;
        if (op.isEmpty() || op.length() > MAX_OPERATION) {
            return DbOperations.OTHER;
        }
        op = op.toUpperCase(Locale.ROOT);
        for (int i = 0; i < op.length(); i++) {
            char c = op.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '.' || c == '_' || c == '-')) {
                return DbOperations.OTHER;
            }
        }
        return op;
    }
}
