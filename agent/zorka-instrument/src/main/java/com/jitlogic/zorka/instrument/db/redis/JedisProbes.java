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

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.db.DbMetrics;
import com.jitlogic.zorka.instrument.db.DbOperations;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import javax.management.ObjectName;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Probes of Jedis 4.3 to 8.0. A command is a synchronous {@code db} Span around the outermost call, whichever API
 * made it ({@code Jedis}, {@code UnifiedJedis}, {@code RedisClient}).
 *
 * <ul>
 *   <li>{@code JEDIS_COMMAND}: {@code Connection.executeCommand}, the one point of every command but the ones
 *       below.</li>
 *   <li>{@code JEDIS_DIRECT}: the data methods of {@code Jedis} that send and read for themselves.</li>
 *   <li>{@code JEDIS_TX}: {@code exec} and {@code discard} of a transaction, whose queued commands have no Spans.</li>
 *   <li>{@code JEDIS_PIPELINE}: {@code Pipeline.sync} and {@code syncAndReturnAll} (guard
 *       {@value RedisCalls#PIPELINE_GUARD}): one {@code BATCH} Span with the number of queued commands, none for an
 *       empty queue, such as that of the {@code sync} of {@code close} after a {@code sync}.</li>
 *   <li>{@code JEDIS_POOL}: the constructors of {@code util.Pool}: tracks the pool in the pool gauges.</li>
 *   <li>{@code JEDIS_BORROW}: {@code Pool.getResource}: the wait time of a borrow, and the timeouts: the borrows that
 *       fail because the pool has no object to give ({@code NoSuchElementException} of commons-pool2).</li>
 * </ul>
 *
 * <p>Host and port are those of the connection's {@code DefaultJedisSocketFactory}; a socket factory of the
 * application has none. A connection has no database index.</p>
 *
 * <p>A pool is named by the {@code name} of its JMX registration ({@code pool}, {@code pool1}, …), else
 * {@code jedis-<n>} in the order of construction. Pools whose names can no longer be kept are {@code jedis-other}, so
 * that a pool never gets a new label with every borrow.</p>
 *
 * <p>The names differ from those of {@code db/jdbc} ({@code PoolNames}) only past that limit: {@code PoolNames} gives a
 * further pool no name, here it is {@code jedis-other}, so that the wait time and timeouts of such pools still have a
 * series. Hence a helper of this class's own.</p>
 */
final class JedisProbes {

    private static final String JEDIS = "redis.clients.jedis.";
    private static final String CONNECTION = JEDIS + "Connection";
    private static final String POOL = JEDIS + "util.Pool";

    /** Most pools whose name is kept, and most causes looked at. */
    private static final int MAX_POOLS = 1000;
    private static final int MAX_CAUSES = 10;

    /** Numbers the pools without a JMX name, for the life of the JVM. */
    private static final AtomicInteger UNNAMED = new AtomicInteger();

    /** The {@code Jedis} methods that do not go through {@code executeCommand}; each is named after its command. */
    private static final String DIRECT_METHODS =
        "~(ping|select|publish|watch|unwatch|flushDB|flushAll|dbSize|info|echo)";

    private static final String THIS = "THIS";
    private static final String ARG = "ARG";
    private static final String METHOD = "METHOD";
    private static final String NAME = "NAME";
    private static final String ERR = "ERR";

    private static final TypeCheck COMMAND_OBJECT = TypeCheck.of(JEDIS + "CommandObject");
    private static final TypeCheck COMMAND_ARGUMENTS = TypeCheck.of(JEDIS + "CommandArguments");
    private static final TypeCheck SOCKET_FACTORY = TypeCheck.of(JEDIS + "DefaultJedisSocketFactory");

    private final Spy spy;
    private final Dyn dyn;
    private final RedisCalls calls;
    private final WeakIdentityMap<String> poolNames = new WeakIdentityMap<String>(MAX_POOLS);

    JedisProbes(ModuleContext ctx, RedisCalls calls) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.calls = calls;
    }

    void register(ProbeGroup group) {
        group.add(command(), direct(), transaction(), pipeline(), pool(group.metrics()), borrow(group.metrics()));
    }

    private SpyDefinition command() {
        return calls.sync("JEDIS_COMMAND", RedisCalls.GUARD,
                spy.fetchArg(THIS, 0), spy.fetchArg(ARG, 1), sentName(), server())
            .include(executeCommand(JEDIS + "CommandObject"), executeCommand(JEDIS + "CommandArguments"),
                executeCommand(JEDIS + "commands.ProtocolCommand"));
    }

    private SpyMatcher executeCommand(String argType) {
        return spy.byMethod(Spy.AC_PUBLIC, CONNECTION, "executeCommand", null, argType, Spy.SM_NOARGS);
    }

    private SpyDefinition direct() {
        return calls.sync("JEDIS_DIRECT", RedisCalls.GUARD,
                spy.fetchArg(THIS, 0), spy.get(METHOD, ".CTX", "methodName"), methodName(), clientServer())
            .include(spy.byMethod(Spy.AC_PUBLIC, JEDIS + "Jedis", DIRECT_METHODS, null));
    }

    private SpyDefinition transaction() {
        // TransactionBase: up to Jedis 6, where Transaction.exec calls it
        return calls.sync("JEDIS_TX", RedisCalls.GUARD,
                spy.fetchArg(THIS, 0), spy.get(METHOD, ".CTX", "methodName"), methodName(), clientServer())
            .include(end(JEDIS + "Transaction", "exec"), end(JEDIS + "Transaction", "discard"),
                end(JEDIS + "TransactionBase", "exec"), end(JEDIS + "TransactionBase", "discard"));
    }

    private SpyDefinition pipeline() {
        return calls.sync("JEDIS_PIPELINE", RedisCalls.PIPELINE_GUARD,
                spy.fetchArg(THIS, 0), queued(), spy.put(DbMetrics.OPERATION, DbOperations.BATCH), clientServer())
            .include(end(JEDIS + "Pipeline", "sync"), end(JEDIS + "Pipeline", "syncAndReturnAll"));
    }

    /** The queued commands of a pipeline in {@code THIS}: its batch size; none queued drops the record. */
    private SpyProcessor queued() {
        return rec -> {
            int width = RedisCalls.size(dyn.field(rec.get(THIS), "pipelinedResponses"));
            if (width == 0) {
                return null;
            }
            RedisCalls.batchSize(rec, width);
            return rec;
        };
    }

    private SpyDefinition pool(Metrics metrics) {
        DbMetrics.PoolGauges gauges = DbMetrics.poolGauges(metrics)
            .used("numActive").idle("numIdle").max("maxTotal").pending("numWaiters")
            .idleMax("maxIdle").idleMin("minIdle");
        return spy.instrument("JEDIS_POOL")
            .include(spy.byMethod(0, POOL, "<init>", null))
            .onReturn(spy.fetchArg(THIS, 0), poolName(NAME), gauges.trackState(spy, THIS, NAME));
    }

    private SpyDefinition borrow(Metrics metrics) {
        CallMetric waitTime = DbMetrics.poolWaitTime(metrics);
        CounterMetric timeouts = DbMetrics.poolTimeouts(metrics);
        return spy.instrument("JEDIS_BORROW")
            .include(spy.byMethod(Spy.AC_PUBLIC, POOL, "getResource", null, Spy.SM_NOARGS))
            .onEnter(spy.fetchArg(THIS, 0), poolName(DbMetrics.POOL))
            .onError(spy.fetchError(ERR), borrowFailed(timeouts))
            .onSubmit(spy.callStats(waitTime, "T", DbMetrics.POOL));
    }

    /** The name of the pool in {@code THIS}: the same for its gauges and its borrows. */
    private SpyProcessor poolName(String field) {
        return rec -> {
            Object pool = rec.get(THIS);
            if (pool != null) {
                rec.put(field, name(pool));
            }
            return rec;
        };
    }

    private String name(Object pool) {
        String name = poolNames.get(pool);
        if (name != null) {
            return name;
        }
        synchronized (poolNames) {
            name = poolNames.get(pool);
            if (name == null) {
                Object jmx = dyn.call(pool, "getJmxName");
                String own = jmx instanceof ObjectName ? ((ObjectName) jmx).getKeyProperty("name") : null;
                name = own != null ? own : "jedis-" + UNNAMED.incrementAndGet();
                poolNames.put(pool, name);
                if (own == null && poolNames.get(pool) == null) {
                    return "jedis-other";
                }
            }
            return name;
        }
    }

    private SpyProcessor borrowFailed(CounterMetric timeouts) {
        return rec -> {
            Object err = rec.get(ERR);
            Object name = rec.get(DbMetrics.POOL);
            if (err instanceof Throwable) {
                rec.put(Spy.ERROR_TYPE, err.getClass().getName());
                if (name instanceof String && exhausted((Throwable) err)) {
                    timeouts.add(1, (String) name);
                }
            }
            return rec;
        };
    }

    private static boolean exhausted(Throwable thrown) {
        try {
            Throwable t = thrown;
            for (int i = 0; t != null && i < MAX_CAUSES; i++, t = t.getCause()) {
                if (t instanceof NoSuchElementException) {
                    return true;
                }
            }
        } catch (Throwable e) {
            // a getCause of the application that throws
        }
        return false;
    }

    private SpyMatcher end(String type, String method) {
        return spy.byMethod(Spy.AC_PUBLIC, type, method, null, Spy.SM_NOARGS);
    }

    /** The command of {@code executeCommand}'s argument, as it goes on the wire. */
    private SpyProcessor sentName() {
        return rec -> {
            Object argument = rec.get(ARG);
            RedisViews.Rawable command;
            if (COMMAND_OBJECT.is(argument)) {
                RedisViews.JedisArguments arguments = dyn.as(RedisViews.JedisCommand.class, argument).getArguments();
                command = arguments != null ? arguments.getCommand() : null;
            } else if (COMMAND_ARGUMENTS.is(argument)) {
                command = dyn.as(RedisViews.JedisArguments.class, argument).getCommand();
            } else {
                command = dyn.as(RedisViews.Rawable.class, argument);
            }
            byte[] raw = command != null ? command.getRaw() : null;
            rec.put(DbMetrics.OPERATION,
                RedisCalls.operation(raw != null ? new String(raw, StandardCharsets.US_ASCII) : null));
            return rec;
        };
    }

    /** A method named after its command: {@code flushDB} is {@code FLUSHDB}. */
    private static SpyProcessor methodName() {
        return rec -> {
            Object method = rec.get(METHOD);
            rec.put(DbMetrics.OPERATION,
                RedisCalls.operation(method != null ? method.toString().toUpperCase(Locale.ROOT) : null));
            return rec;
        };
    }

    /** Server of a {@code Connection} in {@code THIS}. */
    private SpyProcessor server() {
        return rec -> {
            server(rec.get(THIS), rec);
            return rec;
        };
    }

    /** Server of the connection of a {@code Jedis}, {@code Transaction} or {@code Pipeline} in {@code THIS}. */
    private SpyProcessor clientServer() {
        return rec -> {
            server(dyn.field(rec.get(THIS), "connection"), rec);
            return rec;
        };
    }

    private void server(Object connection, Map<String, Object> rec) {
        Object factory = dyn.field(connection, "socketFactory");
        if (!SOCKET_FACTORY.is(factory)) {
            return;
        }
        Object address = dyn.field(factory, "hostAndPort");
        Object host = dyn.field(address, "host");
        if (host != null) {
            rec.put(DbMetrics.SERVER, host.toString());
            rec.put(RedisCalls.PORT, dyn.field(address, "port"));
        }
    }
}
