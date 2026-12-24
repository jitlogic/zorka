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
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyDefinition;
import com.jitlogic.zorka.api.SpyMatcher;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.instrument.TypeCheck;
import com.jitlogic.zorka.instrument.db.DbMetrics;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Probe Group {@code jdbc.pool}: the connection pools HikariCP, DBCP2, Tomcat JDBC, UCP and Vibur. Each pool is
 * tracked by weak reference when it is made, and read by the state gauges on the collector thread; every borrow feeds
 * {@code db.client.connection.wait_time} and, when the pool gave up waiting, {@code db.client.connection.timeouts}.
 * UCP has neither a borrow method nor a timeout exception that all its versions share: its totals are copied from its
 * statistics on the collector thread.
 *
 * <p>The group needs neither group {@code jdbc} nor the tracer: it opens no Span.</p>
 */
final class JdbcPoolProbes {

    /** Name of the Probe Group. */
    static final String GROUP = "jdbc.pool";

    /** Shared by the borrow Probes: a borrow method that calls another one counts once. */
    private static final String BORROW_GUARD = "jdbc.pool.borrow";

    private static final String HIKARI_POOL = "com.zaxxer.hikari.pool.HikariPool";

    private static final String DBCP2_DATA_SOURCE = "org.apache.commons.dbcp2.PoolingDataSource";
    private static final String TOMCAT_POOL = "org.apache.tomcat.jdbc.pool.ConnectionPool";
    private static final String UCP_DATA_SOURCE = "oracle.ucp.jdbc.PoolDataSourceImpl";
    private static final String VIBUR_DATA_SOURCE = "org.vibur.dbcp.ViburDBCPDataSource";

    private static final String THIS = "THIS";
    /** The first argument of a capture method. */
    private static final String ARG = "POOL_ARG";
    private static final String ERR = "ERR";
    private static final String TIMEOUT = "POOL_TIMEOUT";

    /** What differs between the libraries. */
    private static final class Library {

        /** Prefix of the generated pool names. */
        private final String type;
        private final DbMetrics.PoolGauges gauges;
        /** Reads the name the pool has from its key object; null results for a library without names. */
        private final Function<Object, Object> ownName;

        private Library(String type, DbMetrics.PoolGauges gauges, Function<Object, Object> ownName) {
            this.type = type;
            this.gauges = gauges;
            this.ownName = ownName;
        }
    }

    /** A UCP data source, held weakly, with the totals its statistics had when last read (collector thread only). */
    private static final class UcpPool extends WeakReference<Object> {

        private final long[] last = new long[3];

        private UcpPool(Object dataSource) {
            super(dataSource);
        }

        /** @return what a total grew by since it was last read; a lower one began again from 0 with a new pool */
        private long grownBy(int index, Number total) {
            long now = total.longValue();
            long grown = now >= last[index] ? now - last[index] : now;
            last[index] = now;
            return grown;
        }
    }

    private final Spy spy;
    private final Dyn dyn;
    private final PoolNames names = new PoolNames(PoolNames.MAX);
    private final CounterMetric timeouts;
    private final CallMetric waitTime;
    /** The UCP pools named, for {@link #copyUcpTotals}: application threads add, the collector thread prunes. */
    private final Queue<UcpPool> ucpPools = new ConcurrentLinkedQueue<UcpPool>();
    /** Borrows and wait time (ms) of all UCP pools a name has had; collector thread only. */
    private final Map<String, long[]> ucpWaits = new HashMap<String, long[]>();

    JdbcPoolProbes(ModuleContext ctx, ProbeGroup group) {
        this.spy = ctx.spy();
        this.dyn = ctx.dyn();
        this.timeouts = DbMetrics.poolTimeouts(group.metrics());
        this.waitTime = DbMetrics.poolWaitTime(group.metrics());

        hikari(group);
        dbcp2(group);
        tomcat(group);
        ucp(group);
        vibur(group);
    }

    /** @return number of UCP pool names that have totals kept (collector thread only) */
    int ucpNames() {
        return ucpWaits.size();
    }

    private void hikari(ProbeGroup group) {
        Library hikari = new Library("hikari", DbMetrics.poolGauges(group.metrics())
            .used("activeConnections")
            .idle("idleConnections")
            .max(".config", "maximumPoolSize")
            .pending("threadsAwaitingConnection")
            .idleMin(".config", "minimumIdle"),
            pool -> dyn.field(pool, "poolName"));

        group.add(
            capture("HIKARI_POOL", hikari, spy.byMethod(0, HIKARI_POOL, "<init>", null,
                "com.zaxxer.hikari.HikariConfig", Spy.SM_NOARGS)),
            borrow("HIKARI_BORROW", hikari, thisObject(), isA("java.sql.SQLTransientConnectionException"),
                spy.byMethod(Spy.AC_PUBLIC, HIKARI_POOL, "getConnection", null, "long", Spy.SM_NOARGS)));
    }

    /** The key and the gauge object is the commons-pool behind the data source that {@code BasicDataSource} builds. */
    private void dbcp2(ProbeGroup group) {
        Library dbcp2 = new Library("dbcp2", DbMetrics.poolGauges(group.metrics())
            .used("numActive")
            .idle("numIdle")
            .max("maxTotal")
            .pending("numWaiters")
            .idleMax("maxIdle")
            .idleMin("minIdle"),
            pool -> null);
        Predicate<Throwable> sqlException = isA("java.sql.SQLException");
        Predicate<Throwable> noElement = isA("java.util.NoSuchElementException");

        group.add(
            spy.instrument("DBCP2_POOL")
                .onReturn(spy.fetchArg(ARG, 1), track(dbcp2, ARG, ARG, null))
                .include(spy.byMethod(0, DBCP2_DATA_SOURCE, "<init>", null, "org.apache.commons.pool2.ObjectPool",
                    Spy.SM_NOARGS)),
            borrow("DBCP2_BORROW", dbcp2, rec -> dyn.field(rec.get(THIS), "pool"),
                e -> sqlException.test(e) && noElement.test(e.getCause()),
                spy.byMethod(Spy.AC_PUBLIC, DBCP2_DATA_SOURCE, "getConnection", null, Spy.SM_NOARGS)));
    }

    private void tomcat(ProbeGroup group) {
        Library tomcat = new Library("tomcat-jdbc", DbMetrics.poolGauges(group.metrics())
            .used("active")
            .idle("idle")
            .max("poolProperties", "maxActive")
            .pending("waitCount")
            .idleMax("poolProperties", "maxIdle")
            .idleMin("poolProperties", "minIdle"),
            pool -> dyn.call(pool, "getName"));

        group.add(
            capture("TOMCAT_POOL", tomcat, spy.byMethod(0, TOMCAT_POOL, "<init>", null,
                "org.apache.tomcat.jdbc.pool.PoolConfiguration", Spy.SM_NOARGS)),
            borrow("TOMCAT_BORROW", tomcat, thisObject(), isA("org.apache.tomcat.jdbc.pool.PoolExhaustedException"),
                spy.byMethod(Spy.AC_PUBLIC, TOMCAT_POOL, "getConnection", null, Spy.SM_NOARGS),
                spy.byMethod(Spy.AC_PUBLIC, TOMCAT_POOL, "getConnection", null, "String", "String",
                    Spy.SM_NOARGS)));
    }

    /**
     * A UCP pool is made by {@code createPoolWithDefaultProperties}, once, or started by the application with
     * {@code startPool}. The protected {@code startPool} is left out: every borrow runs it.
     */
    private void ucp(ProbeGroup group) {
        Library ucp = new Library("ucp", DbMetrics.poolGauges(group.metrics())
            .used("borrowedConnectionsCount")
            .idle("availableConnectionsCount")
            .max("maxPoolSize")
            .pending("statistics", "pendingRequestsCount"),
            dataSource -> dyn.call(dataSource, "getConnectionPoolName"));

        group.add(spy.instrument("UCP_POOL")
            .onReturn(spy.fetchArg(THIS, 0),
                track(ucp, THIS, THIS, dataSource -> ucpPools.add(new UcpPool(dataSource))))
            .include(
                spy.byMethod(0, UCP_DATA_SOURCE, "createPoolWithDefaultProperties", null, Spy.SM_NOARGS),
                spy.byMethod(Spy.AC_PUBLIC, UCP_DATA_SOURCE, "startPool", null)));
        group.metrics().onCollect(this::copyUcpTotals);
    }

    /**
     * Adds what the statistics of each live UCP pool grew by to the wait time and the timeouts of its name (collector
     * thread). A pool that is gone, or whose statistics cannot be read, leaves them as they are.
     *
     * <p>A pool made anew under the name of one that is gone adds to its sum. Once more than {@link PoolNames#MAX}
     * names have a sum, those of names without a live pool are dropped: an application that keeps making unnamed pools,
     * each with a new name, does not pile them up. The wait time of a dropped name that comes back starts again from 0;
     * its timeouts go on.</p>
     */
    private void copyUcpTotals() {
        Set<String> live = new HashSet<String>();
        for (Iterator<UcpPool> it = ucpPools.iterator(); it.hasNext(); ) {
            UcpPool pool = it.next();
            Object dataSource = pool.get();
            if (dataSource == null) {
                it.remove();
                continue;
            }
            String name = names.get(dataSource);
            live.add(name);
            Object statistics = dyn.get(dataSource, "statistics");
            Object borrowed = dyn.get(statistics, "cumulativeConnectionBorrowedCount");
            Object waitMillis = dyn.get(statistics, "cumulativeConnectionWaitTime");
            Object failed = dyn.get(statistics, "cumulativeFailedConnectionWaitCount");
            if (borrowed instanceof Number && waitMillis instanceof Number && failed instanceof Number) {
                long[] sum = ucpWaits.computeIfAbsent(name, n -> new long[2]);
                sum[0] += pool.grownBy(0, (Number) borrowed);
                sum[1] += pool.grownBy(1, (Number) waitMillis);
                waitTime.setTotals(sum[0], TimeUnit.MILLISECONDS.toNanos(sum[1]), name);
                // added, not set: pools of other libraries may feed the same series
                timeouts.add(pool.grownBy(2, (Number) failed), name);
            }
        }
        if (ucpWaits.size() > PoolNames.MAX) {
            ucpWaits.keySet().retainAll(live);
        }
    }

    /**
     * The key is the data source; the gauges are read from the {@code ViburMonitoring} that {@code start()} makes for
     * its MBean, which it does unless {@code enableJMX} is off.
     */
    private void vibur(ProbeGroup group) {
        Library vibur = new Library("vibur", DbMetrics.poolGauges(group.metrics())
            .used("poolTaken")
            .idle("poolRemainingCreated")
            .max("poolMaxSize")
            .pending(".dataSource", "pool", ".takeSemaphore", "queueLength"),
            dataSource -> dyn.call(dataSource, "getName"));

        group.add(
            spy.instrument("VIBUR_POOL")
                .onReturn(spy.fetchArg(THIS, 0), spy.fetchArg(ARG, 1), track(vibur, ARG, THIS, null))
                .include(spy.byMethod(0, "org.vibur.dbcp.ViburMonitoring", "<init>", null, VIBUR_DATA_SOURCE,
                    Spy.SM_NOARGS)),
            borrow("VIBUR_BORROW", vibur, thisObject(), isA("java.sql.SQLTimeoutException"),
                spy.byMethod(Spy.AC_PUBLIC, VIBUR_DATA_SOURCE, "getConnection", null, Spy.SM_NOARGS)));
    }

    /** A pool that is its own key, captured on the return of the matched methods. */
    private SpyDefinition capture(String name, Library lib, SpyMatcher... matchers) {
        return spy.instrument(name)
            .onReturn(spy.fetchArg(THIS, 0), track(lib, THIS, THIS, null))
            .include(matchers);
    }

    /**
     * Names the pool of a key object and tracks its gauge object, once per key. Only queues it: no getter of the
     * gauges runs on the application thread.
     *
     * @param named given each key tracked here; null for none
     */
    private SpyProcessor track(Library lib, String keyField, String objField, Consumer<Object> named) {
        return rec -> {
            try {
                Object key = rec.get(keyField);
                Object pool = rec.get(objField);
                if (key != null && pool != null) {
                    String name = name(lib, key);
                    if (name != null && names.track(key)) {
                        lib.gauges.track(pool, name);
                        if (named != null) {
                            named.accept(key);
                        }
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
    }

    /**
     * One borrow: its duration as wait time, and a timeout when what it threw is the library's timeout signal.
     *
     * @param key the key object of the pool, from the record of the borrow
     */
    private SpyDefinition borrow(String name, Library lib, Function<Map<String, Object>, Object> key,
                                 Predicate<Throwable> isTimeout, SpyMatcher... matchers) {
        SpyProcessor failed = rec -> {
            try {
                Object err = rec.get(ERR);
                if (err instanceof Throwable) {
                    rec.put(Spy.ERROR_TYPE, err.getClass().getName());
                    if (isTimeout.test((Throwable) err)) {
                        rec.put(TIMEOUT, Boolean.TRUE);
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
        SpyProcessor stats = spy.callStats(waitTime, "T", DbMetrics.POOL);
        SpyProcessor record = rec -> {
            try {
                Object pool = key.apply(rec);
                if (pool != null) {
                    String poolName = name(lib, pool);
                    rec.put(DbMetrics.POOL, poolName);
                    stats.process(rec);
                    if (rec.get(TIMEOUT) != null) {
                        timeouts.add(1, poolName);
                    }
                }
            } catch (Throwable e) {
                // never into the application
            }
            return rec;
        };
        return spy.instrument(name).guard(BORROW_GUARD)
            .onEnter(spy.fetchArg(THIS, 0))
            .onError(spy.fetchError(ERR), failed)
            .onSubmit(record)
            .include(matchers);
    }

    /** @return the name of a pool, given now when it has none; a pool named by a borrow has no gauges until a capture */
    private String name(Library lib, Object key) {
        String name = names.get(key);
        if (name == null) {
            names.add(lib.type, key, lib.ownName.apply(key));
            name = names.get(key);
        }
        return name;
    }

    private static Function<Map<String, Object>, Object> thisObject() {
        return rec -> rec.get(THIS);
    }

    private static Predicate<Throwable> isA(String className) {
        TypeCheck type = TypeCheck.of(className);
        return type::is;
    }
}
