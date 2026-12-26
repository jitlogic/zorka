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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ext.Extension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A metric kept in a {@link MetricStore}: its definition and its series. The series live in a concurrent map keyed by
 * the label values (and the error type); the number of series is capped, and what exceeds the cap is counted in one
 * overflow series. Updating needs no lock: a lookup, and a cell updated with atomics.
 *
 * @param <C> the cell type holding the values of one series
 */
public abstract class StoredMetric<C> {

    private static final Logger log = LoggerFactory.getLogger(StoredMetric.class);

    private static final String[] NO_LABELS = new String[0];

    private final MetricDefinition definition;
    private final Extension owner;
    private final int seriesMax;
    /** The name of the setting {@code metrics.series.max} to show in messages. */
    private final String seriesMaxName;
    private volatile boolean familyAccepted = true;
    /** Number of declarations holding this metric (guarded by the store). */
    int references;

    private final ConcurrentHashMap<SeriesKey, C> series = new ConcurrentHashMap<SeriesKey, C>();
    private final AtomicInteger seriesCount = new AtomicInteger();
    private final AtomicReference<C> overflowCell = new AtomicReference<C>();
    private final AtomicBoolean overflowWarned = new AtomicBoolean();
    private final AtomicBoolean labelsWarned = new AtomicBoolean();

    StoredMetric(MetricDefinition definition, Extension owner, int seriesMax, String seriesMaxName) {
        this.definition = definition;
        this.owner = owner;
        this.seriesMax = seriesMax;
        this.seriesMaxName = seriesMaxName;
    }

    public MetricDefinition definition() {
        return definition;
    }

    /** @return the Extension of the first Module that declared it, null for a built-in Module */
    public Extension owner() {
        return owner;
    }

    /** @return false when its Zabbix family was already used by another metric: no family keys for this one */
    public boolean familyAccepted() {
        return familyAccepted;
    }

    void rejectFamily() {
        familyAccepted = false;
    }

    abstract C newCell();

    /** Moves interval values (maximum, peak) of the cells to their last-interval values; the default has none. */
    void rollInterval() {
    }

    /** @return every cell, the overflow one included */
    final List<C> cells() {
        List<C> all = new ArrayList<C>(series.values());
        C over = overflowCell.get();
        if (over != null) {
            all.add(over);
        }
        return all;
    }

    /**
     * Finds or creates the cell of a series.
     *
     * @return the cell, or null when the number of label values does not match the definition (the update is
     *         skipped, one warning per metric)
     */
    final C cell(String[] labelValues, String errorType) {
        String[] labels = labelValues != null ? labelValues : NO_LABELS;
        if (labels.length != definition.labelCount()) {
            wrongLabels(labels.length);
            return null;
        }
        SeriesKey key = new SeriesKey(labels, errorType);
        C cell = series.get(key);
        return cell != null ? cell : create(key);
    }

    /** @return true when the cell is the overflow series (its values are the sum of what went past the cap) */
    final boolean isOverflow(C cell) {
        return cell != null && cell == overflowCell.get();
    }

    private C create(SeriesKey lookup) {
        if (seriesCount.incrementAndGet() > seriesMax) {
            seriesCount.decrementAndGet();
            C again = series.get(lookup); // inserted by another thread while a reservation was held
            return again != null ? again : overflow();
        }
        C fresh = newCell();
        C prev = series.putIfAbsent(lookup.copy(), fresh);
        if (prev != null) {
            seriesCount.decrementAndGet();
            return prev;
        }
        return fresh;
    }

    private C overflow() {
        AgentDiagnostics.inc(AgentDiagnostics.METRIC_OVERFLOWS);
        if (overflowWarned.compareAndSet(false, true)) {
            log.warn("Metric '{}' reached {} series ({}): further label combinations are counted in "
                    + "one series labelled otel.metric.overflow=true.", definition.otelName(), seriesMax, seriesMaxName);
        }
        C cell = overflowCell.get();
        if (cell == null) {
            overflowCell.compareAndSet(null, newCell());
            cell = overflowCell.get();
        }
        return cell;
    }

    private void wrongLabels(int given) {
        if (labelsWarned.compareAndSet(false, true)) {
            log.warn("Metric '{}' has {} label attribute(s) but an update gave {} value(s): updates of that shape "
                    + "are skipped.", definition.otelName(), definition.labelCount(), given);
        }
    }

    /** @return the cell of exactly these label values (no error type), or null when there is no such series */
    final C find(String[] labelValues) {
        return labelValues != null ? series.get(new SeriesKey(labelValues, null)) : null;
    }

    /** Removes a series (gauges); false when there is none or the label count is wrong. */
    final boolean removeSeries(String[] labelValues) {
        String[] labels = labelValues != null ? labelValues : NO_LABELS;
        if (labels.length != definition.labelCount()) {
            wrongLabels(labels.length);
            return false;
        }
        if (series.remove(new SeriesKey(labels, null)) != null) {
            seriesCount.decrementAndGet();
            return true;
        }
        return false;
    }

    /**
     * @return a snapshot of the series ordered by label values (an absent value first), then error type, the
     *         overflow series last; the cells are live
     */
    public final List<Series<C>> series() {
        List<Series<C>> res = new ArrayList<Series<C>>();
        for (java.util.Map.Entry<SeriesKey, C> e : series.entrySet()) {
            res.add(new Series<C>(e.getKey().labels(), e.getKey().errorType(), false, e.getValue()));
        }
        Collections.sort(res, ORDER);
        C over = overflowCell.get();
        if (over != null) {
            res.add(new Series<C>(NO_LABELS, null, true, over));
        }
        return res;
    }

    private static final Comparator<Series<?>> ORDER = new Comparator<Series<?>>() {
        @Override
        public int compare(Series<?> a, Series<?> b) {
            String[] x = a.labelValues(), y = b.labelValues();
            for (int i = 0; i < x.length && i < y.length; i++) {
                int c = compare(x[i], y[i]);
                if (c != 0) {
                    return c;
                }
            }
            int c = Integer.compare(x.length, y.length);
            return c != 0 ? c : compare(a.errorType(), b.errorType());
        }

        private int compare(String a, String b) {
            return a == null ? (b == null ? 0 : -1) : (b == null ? 1 : a.compareTo(b));
        }
    };

    @Override
    public String toString() {
        return definition.toString();
    }
}
