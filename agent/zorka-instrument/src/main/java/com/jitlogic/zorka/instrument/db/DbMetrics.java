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
package com.jitlogic.zorka.instrument.db;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;

/**
 * The one declaration of the shared database metrics: {@code db.client.operation.duration},
 * {@code db.client.response.returned_rows} and the {@code db.client.connection.*} pool metrics. Every Module, Probe
 * Group and store declares them through here, so the declarations are identical and the metrics API shares one metric
 * per name. Label attributes are record fields of the same name ({@link #SYSTEM}, ...): a field missing from the
 * record or holding null leaves its label absent, so a caller sets only what it knows. Processors never throw.
 */
public final class DbMetrics {

    public static final String SYSTEM = "db.system.name";
    public static final String NAMESPACE = "db.namespace";
    public static final String OPERATION = "db.operation.name";
    public static final String COLLECTION = "db.collection.name";
    public static final String SERVER = "server.address";
    public static final String POOL = "db.client.connection.pool.name";
    public static final String STATE = "db.client.connection.state";

    /** A longer {@code db.namespace} is left out of the labels (not of Spans). */
    public static final int MAX_NAMESPACE = 64;

    /** Name of the call metric of database operations. */
    public static final String OPERATION_DURATION = "db.client.operation.duration";
    /** Zabbix family of {@link #OPERATION_DURATION}. */
    public static final String OPERATIONS_FAMILY = "db.client";
    static final String RETURNED_ROWS = "db.client.response.returned_rows";
    static final String CONNECTION_COUNT = "db.client.connection.count";
    static final String CONNECTION_MAX = "db.client.connection.max";
    static final String CONNECTION_PENDING = "db.client.connection.pending_requests";
    static final String CONNECTION_IDLE_MAX = "db.client.connection.idle.max";
    static final String CONNECTION_IDLE_MIN = "db.client.connection.idle.min";
    static final String CONNECTION_TIMEOUTS = "db.client.connection.timeouts";
    static final String CONNECTION_WAIT = "db.client.connection.wait_time";

    /** Private record field of the {@code db.namespace} label (the caller's field is never rewritten). */
    private static final String NS_LABEL = "_DB_NS_LABEL";
    /** Label fields of {@code db.client.operation.duration} besides the namespace. */
    private static final String[] OTHER_LABELS = { SYSTEM, OPERATION, COLLECTION, SERVER };

    private DbMetrics() {
    }

    /** Declares {@code db.client.operation.duration} (Zabbix family {@code db.client}). */
    public static Operations operations(Metrics metrics) {
        return new Operations(metrics.call(OPERATION_DURATION, "s", OPERATIONS_FAMILY, SYSTEM, NAMESPACE, OPERATION,
                COLLECTION, SERVER));
    }

    /** Declares {@code db.client.response.returned_rows}, a counter of rows (Zabbix family {@code db.client.returned_rows}). */
    public static Rows rows(Metrics metrics) {
        return new Rows(metrics.counter(RETURNED_ROWS, "{row}", "db.client.returned_rows", SYSTEM, NAMESPACE));
    }

    /** Starts the pool gauges of one pool library (gauge sets {@code db.client.connection} and {@code .idle}). */
    public static PoolGauges poolGauges(Metrics metrics) {
        return new PoolGauges(metrics);
    }

    /** Declares {@code db.client.connection.timeouts} (label {@link #POOL}); feed it with {@code Spy.count}. */
    public static CounterMetric poolTimeouts(Metrics metrics) {
        return metrics.counter(CONNECTION_TIMEOUTS, "{timeout}", "db.client.connection.timeouts", POOL);
    }

    /** Declares {@code db.client.connection.wait_time} (label {@link #POOL}); feed it with {@code Spy.callStats}. */
    public static CallMetric poolWaitTime(Metrics metrics) {
        return metrics.call(CONNECTION_WAIT, "s", "db.client.connection.wait", POOL);
    }

    /** @return the {@code db.namespace} label value: null for null or longer than {@link #MAX_NAMESPACE} */
    static String namespaceLabel(Object ns) {
        if (ns == null) {
            return null;
        }
        String s = ns.toString();
        return s.length() > MAX_NAMESPACE ? null : s;
    }

    private static String text(Object v) {
        return v != null ? v.toString() : null;
    }

    /** {@code db.client.operation.duration}. */
    public static final class Operations {

        private final CallMetric metric;

        Operations(CallMetric metric) {
            this.metric = metric;
        }

        public CallMetric metric() {
            return metric;
        }

        /**
         * Records a finished call of the record's label fields ({@code Spy.callStats}: error stage,
         * {@code ERROR_TYPE}, {@code callEnter}). Missing label fields are put as null first.
         *
         * @param timeField field holding the duration in nanoseconds
         */
        public SpyProcessor stats(Spy spy, String timeField) {
            final SpyProcessor callStats = spy.callStats(metric, timeField, SYSTEM, NS_LABEL, OPERATION, COLLECTION,
                    SERVER);
            return rec -> {
                try {
                    for (String f : OTHER_LABELS) {
                        if (!rec.containsKey(f)) {
                            rec.put(f, null);
                        }
                    }
                    rec.put(NS_LABEL, namespaceLabel(rec.get(NAMESPACE)));
                    callStats.process(rec);
                    rec.remove(NS_LABEL);
                } catch (Throwable e) {
                    // never into the application
                }
                return rec;
            };
        }

        /** Records one call (glue code); a null argument leaves its label absent. */
        public void record(long nanos, String errorType, String system, String namespace, String operation,
                           String collection, String server) {
            metric.record(nanos, errorType, system, namespaceLabel(namespace), operation, collection, server);
        }
    }

    /** {@code db.client.response.returned_rows}. */
    public static final class Rows {

        private final CounterMetric counter;

        Rows(CounterMetric counter) {
            this.counter = counter;
        }

        public CounterMetric metric() {
            return counter;
        }

        /** Adds the number of rows in a record field (a {@code Number} &ge; 0; anything else is ignored). */
        public SpyProcessor add(final String rowsField) {
            return rec -> {
                try {
                    Object n = rec.get(rowsField);
                    if (n instanceof Number) {
                        add(((Number) n).longValue(), text(rec.get(SYSTEM)), text(rec.get(NAMESPACE)));
                    }
                } catch (Throwable e) {
                    // never into the application
                }
                return rec;
            };
        }

        /** Adds rows (glue code); a negative number is ignored, a null label is absent. */
        public void add(long rows, String system, String namespace) {
            if (rows >= 0) {
                counter.add(rows, system, namespaceLabel(namespace));
            }
        }
    }

    /**
     * Pool gauges of one pool library: each method adds one gauge read by the library's getter path; a gauge never
     * added does not exist for that library. Call {@link #trackState} or {@link #track} after the gauge methods.
     */
    public static final class PoolGauges {

        private final Metrics metrics;
        private final GaugeSet connections;
        private GaugeSet idleBounds;

        PoolGauges(Metrics metrics) {
            this.metrics = metrics;
            this.connections = metrics.gaugeSet("db.client.connection", POOL);
        }

        private GaugeSet idleBounds() {
            if (idleBounds == null) {
                idleBounds = metrics.gaugeSet("db.client.connection.idle", POOL);
            }
            return idleBounds;
        }

        /** {@code db.client.connection.count} with {@code db.client.connection.state=used}. */
        public PoolGauges used(String... path) {
            connections.gauge(CONNECTION_COUNT, "{connection}", STATE + "=used", path);
            return this;
        }

        /** {@code db.client.connection.count} with {@code db.client.connection.state=idle}. */
        public PoolGauges idle(String... path) {
            connections.gauge(CONNECTION_COUNT, "{connection}", STATE + "=idle", path);
            return this;
        }

        /** {@code db.client.connection.max}. */
        public PoolGauges max(String... path) {
            connections.gauge(CONNECTION_MAX, "{connection}", null, path);
            return this;
        }

        /** {@code db.client.connection.pending_requests}. */
        public PoolGauges pending(String... path) {
            connections.gauge(CONNECTION_PENDING, "{request}", null, path);
            return this;
        }

        /** {@code db.client.connection.idle.max} (gauge set {@code db.client.connection.idle}). */
        public PoolGauges idleMax(String... path) {
            idleBounds().gauge(CONNECTION_IDLE_MAX, "{connection}", null, path);
            return this;
        }

        /** {@code db.client.connection.idle.min} (gauge set {@code db.client.connection.idle}). */
        public PoolGauges idleMin(String... path) {
            idleBounds().gauge(CONNECTION_IDLE_MIN, "{connection}", null, path);
            return this;
        }

        /** Tracks the pool of a record field in every set of these gauges, named by another field (or generated). */
        public SpyProcessor trackState(Spy spy, String objField, String nameField) {
            final SpyProcessor first = spy.trackState(connections, objField, nameField);
            final SpyProcessor second = idleBounds != null ? spy.trackState(idleBounds, objField, nameField) : null;
            return rec -> {
                try {
                    first.process(rec);
                    if (second != null) {
                        second.process(rec);
                    }
                } catch (Throwable e) {
                    // never into the application
                }
                return rec;
            };
        }

        /** Tracks a pool (glue code) in every set of these gauges. */
        public void track(Object pool, String name) {
            connections.track(pool, name);
            if (idleBounds != null) {
                idleBounds.track(pool, name);
            }
        }
    }
}
