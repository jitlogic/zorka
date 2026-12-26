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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.metrics;

import com.jitlogic.zorka.common.ZorkaSubmitter;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.tracedata.PerfRecord;
import com.jitlogic.zorka.common.tracedata.PerfSample;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.core.Labeled;
import com.jitlogic.zorka.core.util.TaskScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.function.IntSupplier;

/**
 * The collector of declared metrics, one per agent. Scheduled on the agent's task scheduler when the first metric is
 * stored (every {@code metrics.interval} after {@code metrics.delay}) and cancelled when the last one is removed.
 * Each cycle runs the {@code onCollect} observers, rolls the interval values, gives the subscribers their changes, and
 * then, only when an export sink is set (Module {@code metrics} on), submits one {@link PerfRecord} labelled
 * {@link #LABEL} of {@link OtelSample}s to it.
 */
public final class MetricCollector implements Runnable, Labeled, MetricListener {

    private static final Logger log = LoggerFactory.getLogger(MetricCollector.class);

    public static final String LABEL = "OTEL_METRICS";

    /** OTel attribute of the error type of a call metric series (its last label). */
    public static final String ERROR_TYPE_ATTR = "error.type";

    /** OTel attribute, the only label of the overflow series. */
    public static final String OVERFLOW_ATTR = "otel.metric.overflow";

    /** Used when {@code metrics.interval} is zero or negative (same as the {@code metrics.interval} default). */
    public static final long DEFAULT_INTERVAL_MS = 10000;

    private final MetricStore store;
    private final int labelId;
    private final IntSupplier interval;
    private final IntSupplier delay;
    private final String intervalName;
    private final MetricSubscriptions subscriptions;

    private volatile ZorkaSubmitter<SymbolicRecord> sink;

    /** Number of stored metrics (guarded by this). */
    private int metrics;
    /** Scheduled task while metrics exist (guarded by this). */
    private ScheduledFuture<?> task;

    /**
     * @param labelId  symbol id of {@link #LABEL}
     * @param interval {@code metrics.interval} (ms), read when the collector is scheduled
     * @param delay    {@code metrics.delay} (ms), read when the collector is scheduled
     */
    public MetricCollector(MetricStore store, int labelId, IntSupplier interval, IntSupplier delay) {
        this(store, labelId, interval, delay, "metrics.interval");
    }

    /**
     * @param intervalName the name of the setting {@code metrics.interval} to show in messages
     */
    public MetricCollector(MetricStore store, int labelId, IntSupplier interval, IntSupplier delay,
                           String intervalName) {
        this(store, labelId, interval, delay, intervalName, new MetricSubscriptions(MetricRowSource.NONE));
    }

    /**
     * @param subscriptions published in each cycle, and once more after the last metric is removed
     */
    public MetricCollector(MetricStore store, int labelId, IntSupplier interval, IntSupplier delay,
                           String intervalName, MetricSubscriptions subscriptions) {
        this.store = store;
        this.labelId = labelId;
        this.interval = interval;
        this.delay = delay;
        this.intervalName = intervalName;
        this.subscriptions = subscriptions;
    }

    /** Sets where each cycle submits its record; null: none (cycles still run observers and roll intervals). */
    public void exportTo(ZorkaSubmitter<SymbolicRecord> sink) {
        this.sink = sink;
    }

    @Override
    public String getLabel() {
        return LABEL;
    }

    /** Called by the store under its lock: never calls the store. */
    @Override
    public synchronized void metricAdded(StoredMetric<?> metric) {
        metrics++;
        if (task == null) {
            schedule();
        }
    }

    /**
     * Schedules the collector. A zero or negative {@code metrics.interval} is a config error and the default is used;
     * a failure never leaves the listener (it would fail the Module declaring the metric): it is logged and counted,
     * and the next declaration tries again.
     */
    private void schedule() {
        try {
            long period = interval.getAsInt();
            if (period <= 0) {
                log.error("Invalid " + intervalName + " = " + period + ", using " + DEFAULT_INTERVAL_MS + " ms.");
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
                period = DEFAULT_INTERVAL_MS;
            }
            task = TaskScheduler.instance().schedule(this, period, delay.getAsInt());
        } catch (Throwable e) {
            log.error("Cannot schedule the metric collector: " + e, e);
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            task = null;
        }
    }

    /** Called by the store under its lock: never calls the store, nor a subscriber. */
    @Override
    public synchronized void metricRemoved(StoredMetric<?> metric) {
        if (--metrics != 0) {
            return;
        }
        if (task != null) {
            task.cancel(false);
            task = null;
        }
        if (!subscriptions.isEmpty()) {
            publishOnce();
        }
    }

    /**
     * Lets the subscribers know of the last removals, which no cycle does any more. As in {@link #schedule()} a failure
     * never leaves the listener.
     */
    private void publishOnce() {
        try {
            TaskScheduler.instance().scheduleOnce(subscriptions::publish);
        } catch (Throwable e) {
            log.error("Cannot schedule the last run of the metric collector: " + e, e);
            AgentDiagnostics.inc(AgentDiagnostics.PMON_ERRORS);
        }
    }

    @Override
    public void run() {
        try {
            store.runObservers();
            store.rollInterval();
            subscriptions.publish();
            ZorkaSubmitter<SymbolicRecord> out = sink;
            if (out != null) {
                List<PerfSample> samples = samples();
                if (!samples.isEmpty()) {
                    out.submit(new PerfRecord(System.currentTimeMillis(), labelId, LABEL, samples));
                }
            }
        } catch (Throwable e) {
            log.error("Metric collector cycle failed: " + e, e);
            AgentDiagnostics.inc(AgentDiagnostics.PMON_ERRORS);
        }
    }

    /**
     * @return the samples of every metric in declaration order, its series in the store's order (overflow last); a
     *         call series gives one cumulative bucket sample per bound (the {@code +Inf} one equal to the count), its
     *         count and its sum (in the metric's unit)
     */
    List<PerfSample> samples() {
        List<PerfSample> res = new ArrayList<PerfSample>();
        for (StoredMetric<?> m : store.metrics()) {
            MetricDefinition def = m.definition();
            String[] attrs = def.labelAttrs();
            for (Series<?> s : m.series()) {
                LinkedHashMap<String, Object> a = attrs(attrs, s);
                Object cell = s.cell();
                switch (def.kind()) {
                    case CALL:
                        call(res, def, a, (CallCell) cell);
                        break;
                    case COUNTER:
                        res.add(new OtelSample(def, a, null, null, ((CounterCell) cell).value()));
                        break;
                    default:
                        res.add(new OtelSample(def, a, null, null, ((GaugeCell) cell).value()));
                }
            }
        }
        return res;
    }

    private static LinkedHashMap<String, Object> attrs(String[] names, Series<?> s) {
        LinkedHashMap<String, Object> a = new LinkedHashMap<String, Object>();
        if (s.overflow()) {
            a.put(OVERFLOW_ATTR, "true");
            return a;
        }
        String[] values = s.labelValues();
        for (int i = 0; i < names.length && i < values.length; i++) {
            if (values[i] != null) {
                a.put(names[i], values[i]);
            }
        }
        if (s.errorType() != null) {
            a.put(ERROR_TYPE_ATTR, s.errorType());
        }
        return a;
    }

    private static void call(List<PerfSample> res, MetricDefinition def, LinkedHashMap<String, Object> a, CallCell c) {
        double[] bounds = c.bounds();
        // Buckets first, the count last: a call recorded in between raises the count (it is incremented before its
        // bucket), so no cumulative value exceeds the +Inf one (the count).
        long[] cumulative = new long[bounds.length];
        long sum = 0;
        for (int i = 0; i < bounds.length; i++) {
            sum += c.bucket(i);
            cumulative[i] = sum;
        }
        long count = Math.max(c.count(), sum);
        for (int i = 0; i < bounds.length; i++) {
            res.add(new OtelSample(def, a, MetricNames.BUCKET, bounds[i], i == bounds.length - 1 ? count : cumulative[i]));
        }
        res.add(new OtelSample(def, a, MetricNames.COUNT, null, count));
        double div = "ms".equals(def.unit()) ? 1e6 : 1e9;
        res.add(new OtelSample(def, a, MetricNames.SUM, null, c.sumNanos() / div));
    }
}
