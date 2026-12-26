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
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private final String seriesMaxName;
    /** Metrics by name, in declaration order (guarded by this). */
    private final Map<String, StoredMetric<?>> metrics = new LinkedHashMap<String, StoredMetric<?>>();
    /** Zabbix family to the name of the metric that holds it (guarded by this). */
    private final Map<String, String> families = new HashMap<String, String>();
    /** Zabbix family to the gauge sets sharing its keys (guarded by this). */
    private final Map<String, StateGaugeFamily> gaugeFamilies = new HashMap<String, StateGaugeFamily>();
    /** Instance names of gauge sets in use, per instance label (guarded by this). */
    private final Map<String, Map<String, Claim>> names = new HashMap<String, Map<String, Claim>>();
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
        this(seriesMax, "metrics.series.max");
    }

    /**
     * @param seriesMaxName the name of the setting {@code metrics.series.max} to show in messages
     */
    public MetricStore(IntSupplier seriesMax, String seriesMaxName) {
        this.seriesMax = seriesMax;
        this.seriesMaxName = seriesMaxName;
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
                return new StoredCall(def, owner, max, seriesMaxName);
            case COUNTER:
                return new StoredCounter(def, owner, max, seriesMaxName);
            default:
                return new StoredGauge(def, owner, max, seriesMaxName);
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

    /** @return the name of the setting {@code metrics.series.max} to show in messages */
    String seriesMaxName() {
        return seriesMaxName;
    }

    /** @return the holder of a family (a metric name or a gauge family's holder), or null */
    public synchronized String familyHolder(String family) {
        return families.get(family);
    }

    /**
     * Joins a gauge set to the shared keys of its Zabbix family: the first set reserves the family (families of
     * metrics and gauge sets share one namespace) and registers its discovery key.
     *
     * @return the family, or null when the family is held by a metric or by sets of another instance label or key
     *         registry (nothing joined)
     */
    synchronized StateGaugeFamily joinGaugeFamily(String family, String instanceLabel, ZabbixKeyRegistry keys,
                                                  Extension owner, StateGaugeSet set) {
        StateGaugeFamily f = gaugeFamilies.get(family);
        if (f == null) {
            if (families.containsKey(family)) {
                return null;
            }
            f = new StateGaugeFamily(family, instanceLabel, keys);
            families.put(family, f.holder);
            gaugeFamilies.put(family, f);
            f.start(owner);
        } else if (!f.instanceLabel.equals(instanceLabel) || f.keys != keys) {
            return null;
        }
        f.join(set);
        return f;
    }

    /**
     * Registers the key of a stat of a gauge family on its first declaration.
     *
     * @return false when the stat already has a key of another arity
     */
    synchronized boolean gaugeFamilyStat(StateGaugeFamily f, String stat, int arity, Extension owner) {
        return f.stat(stat, arity, owner);
    }

    /** Leaves a gauge family; the last member removes its keys and releases the family. */
    synchronized void leaveGaugeFamily(StateGaugeFamily f, StateGaugeSet set) {
        if (f.leave(set) && gaugeFamilies.get(f.family) == f) {
            f.removeKeys();
            gaugeFamilies.remove(f.family);
            if (f.holder.equals(families.get(f.family))) {
                families.remove(f.family);
            }
        }
    }

    /**
     * A claimed instance name: the object it names (weakly, null for none) and the family of each set holding it (one
     * entry per claim, null for a set with no family).
     */
    private static final class Claim {
        WeakReference<Object> ref;
        final List<String> families = new ArrayList<String>(2);

        Claim(Object obj, String family) {
            this.ref = obj != null ? new WeakReference<Object>(obj) : null;
            families.add(family);
        }

        /**
         * @return true when a set of {@code family} may share this name for {@code obj}: the claim names the same
         * object, or an object already collected (its sets release it on their next cycle), and no set of that family
         * holds the name yet
         */
        boolean shareableWith(Object obj, String family) {
            if (obj == null || ref == null || (family != null && families.contains(family))) {
                return false;
            }
            Object named = ref.get();
            return named == obj || named == null;
        }
    }

    /**
     * Claims an instance name under an instance label, unique agent-wide: {@code base} when free, else
     * {@code base#2}, {@code base#3}, …. The same object claiming the same base again from a set of another family (or
     * of no family) gets the name it already has; so does an object replacing one already collected whose sets have
     * not released the name yet (the claim is taken over).
     *
     * @param obj    the object named, or null
     * @param family the Zabbix family of the claiming set, or null
     * @return the claimed name (release it once per claim, with the same family)
     */
    public synchronized String claimName(String label, String base, Object obj, String family) {
        Map<String, Claim> taken = names.get(label);
        if (taken == null) {
            taken = new HashMap<String, Claim>();
            names.put(label, taken);
        }
        String name = base;
        for (int i = 2; ; i++) {
            Claim c = taken.get(name);
            if (c == null) {
                taken.put(name, new Claim(obj, family));
                return name;
            }
            if (c.shareableWith(obj, family)) {
                if (c.ref.get() == null) {
                    c.ref = new WeakReference<Object>(obj);
                }
                c.families.add(family);
                return name;
            }
            name = base + "#" + i;
        }
    }

    /** Releases one claim of a name claimed by {@link #claimName}. */
    public synchronized void releaseName(String label, String name, String family) {
        Map<String, Claim> taken = names.get(label);
        Claim c = taken != null ? taken.get(name) : null;
        if (c != null && c.families.remove(family) && c.families.isEmpty()) {
            taken.remove(name);
            if (taken.isEmpty()) {
                names.remove(label);
            }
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
                    log.warn("Metric observer failed (logged once per observer): " + ThrowableUtil.text(e), e);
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
