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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;

/**
 * The metrics of one agent: declared metrics by OpenTelemetry name, reference counted, with their listeners and the
 * observers Modules registered with {@code onCollect}.
 *
 * <p>Declaring, releasing and listener calls are rare and synchronize on the store. Updating a metric never touches
 * the store: the handle a declaration returns is the metric itself.</p>
 */
public final class MetricStore {

    private static final Logger log = LoggerFactory.getLogger(MetricStore.class);

    /** Handle of a registered observer. */
    public interface Registration extends AutoCloseable {
        /** Removes the observer. */
        @Override
        void close();
    }

    private final IntSupplier seriesMax;
    /** Metrics by name, in declaration order (guarded by this). */
    private final Map<String, StoredMetric<?>> metrics = new LinkedHashMap<String, StoredMetric<?>>();
    /** Zabbix family to the name of the metric that holds it (guarded by this). */
    private final Map<String, String> families = new HashMap<String, String>();
    /** Instance names of gauge sets in use, per instance label (guarded by this). */
    private final Map<String, Set<String>> names = new HashMap<String, Set<String>>();
    private final List<MetricListener> listeners = new CopyOnWriteArrayList<MetricListener>();
    private final List<Observer> observers = new CopyOnWriteArrayList<Observer>();

    private static final class Observer {
        final Runnable task;
        final AtomicBoolean warned = new AtomicBoolean();

        Observer(Runnable task) {
            this.task = task;
        }
    }

    /**
     * @param seriesMax {@code metrics.series.max}; read when a metric is created
     */
    public MetricStore(IntSupplier seriesMax) {
        this.seriesMax = seriesMax;
    }

    /**
     * Declares a metric. An equal definition returns the existing metric and counts one more reference.
     *
     * @param owner the Extension of the declaring Module, null for a built-in one (the first declarer owns the metric)
     * @return the metric, or null after a configuration error (a different definition under the same name): nothing
     *         is held
     */
    public StoredMetric<?> declare(MetricDefinition def, Extension owner) {
        return declare(def, owner, -1);
    }

    /**
     * Declares a metric as {@link #declare(MetricDefinition, Extension)} does, with its own series cap when it is
     * created (an existing metric keeps its cap).
     *
     * @param seriesCap the most series of a new metric, or -1 for {@code metrics.series.max}
     */
    public synchronized StoredMetric<?> declare(MetricDefinition def, Extension owner, int seriesCap) {
        StoredMetric<?> known = metrics.get(def.otelName());
        if (known != null) {
            if (!known.definition().equals(def)) {
                configError(owner, "Metric '" + def.otelName() + "' is declared as " + def + " but already exists as "
                        + known.definition() + ": declaration ignored.");
                return null;
            }
            known.references++;
            return known;
        }
        StoredMetric<?> m = create(def, owner, seriesCap >= 0 ? seriesCap : seriesMax.getAsInt());
        m.references = 1;
        String family = def.zabbixFamily();
        if (family != null) {
            String holder = families.get(family);
            if (holder != null) {
                m.rejectFamily();
                configError(owner, "Zabbix family '" + family + "' of metric '" + def.otelName()
                        + "' is already used by " + (metrics.containsKey(holder) ? "metric '" + holder + "'" : holder)
                        + ": no keys for it.");
            } else {
                families.put(family, def.otelName());
            }
        }
        metrics.put(def.otelName(), m);
        for (MetricListener l : listeners) {
            l.metricAdded(m);
        }
        return m;
    }

    private StoredMetric<?> create(MetricDefinition def, Extension owner, int max) {
        switch (def.kind()) {
            case CALL:
                return new StoredCall(def, owner, max);
            case COUNTER:
                return new StoredCounter(def, owner, max);
            default:
                return new StoredGauge(def, owner, max);
        }
    }

    /** Gives up one reference; the last one removes the metric, its series and its family. */
    public synchronized void release(StoredMetric<?> metric) {
        String name = metric.definition().otelName();
        if (metrics.get(name) != metric || --metric.references > 0) {
            return;
        }
        metrics.remove(name);
        String family = metric.definition().zabbixFamily();
        if (family != null && name.equals(families.get(family))) {
            families.remove(family);
        }
        for (MetricListener l : listeners) {
            l.metricRemoved(metric);
        }
    }

    /** @return {@code metrics.series.max}, read now */
    public int seriesMax() {
        return seriesMax.getAsInt();
    }

    /**
     * Reserves a Zabbix family for a holder other than a metric (a gauge set): families of metrics and gauge sets
     * share one namespace.
     *
     * @return false when the family is already used (nothing reserved)
     */
    public synchronized boolean reserveFamily(String family, String holder) {
        if (families.containsKey(family)) {
            return false;
        }
        families.put(family, holder);
        return true;
    }

    /** @return the holder of a family (a metric name or what {@link #reserveFamily} was given), or null */
    public synchronized String familyHolder(String family) {
        return families.get(family);
    }

    /** Gives up a family reserved by {@link #reserveFamily}, if the holder still holds it. */
    public synchronized void releaseFamily(String family, String holder) {
        if (holder.equals(families.get(family))) {
            families.remove(family);
        }
    }

    /**
     * Claims an instance name under an instance label, unique agent-wide: {@code base} when free, else
     * {@code base#2}, {@code base#3}, ….
     *
     * @return the claimed name
     */
    public synchronized String claimName(String label, String base) {
        Set<String> taken = names.get(label);
        if (taken == null) {
            taken = new HashSet<String>();
            names.put(label, taken);
        }
        String name = base;
        for (int i = 2; !taken.add(name); i++) {
            name = base + "#" + i;
        }
        return name;
    }

    /** Releases a name claimed by {@link #claimName}. */
    public synchronized void releaseName(String label, String name) {
        Set<String> taken = names.get(label);
        if (taken != null && taken.remove(name) && taken.isEmpty()) {
            names.remove(label);
        }
    }

    /** @return the metric of that name, or null */
    public synchronized StoredMetric<?> find(String otelName) {
        return metrics.get(otelName);
    }

    /** @return the declared metrics in declaration order (a copy) */
    public synchronized List<StoredMetric<?>> metrics() {
        return new ArrayList<StoredMetric<?>>(metrics.values());
    }

    public void addListener(MetricListener listener) {
        listeners.add(listener);
    }

    public void removeListener(MetricListener listener) {
        listeners.remove(listener);
    }

    /** Registers an observer, which {@link #runObservers()} runs; close the registration to remove it. */
    public Registration onCollect(Runnable task) {
        final Observer o = new Observer(task);
        observers.add(o);
        return new Registration() {
            @Override
            public void close() {
                observers.remove(o);
            }
        };
    }

    /** Runs every observer; one that throws is logged once and the rest still run. */
    public void runObservers() {
        for (Observer o : observers) {
            try {
                o.task.run();
            } catch (Throwable e) {
                if (o.warned.compareAndSet(false, true)) {
                    log.warn("Metric observer failed (logged once per observer): " + e, e);
                }
            }
        }
    }

    /** Ends an interval: every call metric's maxima and peak become the last-interval values. */
    public void rollInterval() {
        for (StoredMetric<?> m : metrics()) {
            m.rollInterval();
        }
    }

    /** Reports an error in a declaration: logged, counted, and counted for the owning Extension. */
    public static void configError(Extension owner, String message) {
        log.error(message);
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        if (owner != null) {
            owner.configError();
        }
    }
}
