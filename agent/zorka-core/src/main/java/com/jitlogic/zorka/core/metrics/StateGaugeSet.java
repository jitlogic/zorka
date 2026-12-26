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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * State gauges of tracked objects: objects held by weak reference, their getters read through {@link Dyn#get} by
 * {@link #collect()} on the collector thread, the values set in gauges of a {@link MetricStore} labelled with the
 * instance label and the const labels.
 *
 * <p>Threads: {@link #track}/{@link #enqueue} (application threads) only bump an atomic counter against a volatile
 * bound and offer to a lock-free queue; they neither read the configuration nor log. {@link #collect()} (collector
 * thread) reads {@code metrics.series.max}, logs, and owns the entries; it changes them under this set's monitor,
 * which {@link #close()} also takes, and calls getters and instance-name {@code toString()} with no lock held. Zabbix
 * keys ({@link StateGaugeFamily}, shared by the sets of one family and instance label) read the published names and
 * the metric cells. Lock order: this set, then the store.</p>
 */
public final class StateGaugeSet implements GaugeSet {

    private static final Logger log = LoggerFactory.getLogger(StateGaugeSet.class);

    private final MetricStore store;
    private final ZabbixKeyRegistry keys;
    private final String family;
    private final String instanceLabel;
    private final Extension owner;
    private final String ownerName;
    private final Dyn dyn;
    private final Consumer<MetricDefinition> declared;
    /** The shared keys of the family, or null for no keys. */
    private final StateGaugeFamily shared;

    /** Gauges in declaration order (written by {@link #gauge} and {@link #optionalGauge}, read by the collector and Zabbix keys). */
    private final List<StateGauge> gauges = new CopyOnWriteArrayList<StateGauge>();
    /** Metrics held by this set, by name, and its Zabbix stats (guarded by this). */
    private final Map<String, StoredGauge> metrics = new LinkedHashMap<String, StoredGauge>();
    private final Map<String, String> stats = new HashMap<String, String>();

    private final ConcurrentLinkedQueue<Pending> queue = new ConcurrentLinkedQueue<Pending>();
    private final AtomicInteger pending = new AtomicInteger();
    private final AtomicBoolean dropWarned = new AtomicBoolean();
    /** {@code metrics.series.max}, read at construction and by each cycle (the application thread only reads this). */
    private volatile int seriesMax;
    /** Set by the application thread when the queue was full; the collector logs the warning. */
    private volatile boolean queueFull;

    /** Tracked objects (guarded by this; changed only by the collector and {@link #close()}). */
    private final List<Entry> entries = new ArrayList<Entry>();
    /** Names of live instances, as of the last cycle (immutable). */
    private volatile List<String> liveNames = Collections.emptyList();
    private volatile boolean closed;

    private static final class Pending {
        final Object obj;
        final Object name;

        Pending(Object obj, Object name) {
            this.obj = obj;
            this.name = name;
        }
    }

    private static final class Entry {
        final WeakReference<Object> ref;
        final String name;

        Entry(Object obj, String name) {
            this.ref = new WeakReference<Object>(obj);
            this.name = name;
        }
    }

    /**
     * @param store         the metric store holding the gauges
     * @param keys          the Zabbix key registry, or null for no keys
     * @param family        Zabbix family, or null for no keys
     * @param instanceLabel the label attribute of the instance name
     * @param owner         the Extension of the declaring Module, or null
     * @param ownerName     what declares the set (logs)
     * @param dyn           reads the getters
     * @param declared      told of each metric the set declares (first gauge of each name), or null
     */
    public StateGaugeSet(MetricStore store, ZabbixKeyRegistry keys, String family, String instanceLabel,
                         Extension owner, String ownerName, Dyn dyn, Consumer<MetricDefinition> declared) {
        this.store = store;
        this.keys = keys;
        this.family = family == null || family.isEmpty() ? null : family;
        this.instanceLabel = instanceLabel;
        this.owner = owner;
        this.ownerName = ownerName;
        this.dyn = dyn;
        this.declared = declared;
        this.shared = joinFamily();
        this.seriesMax = store.seriesMax();
    }

    /**
     * Joins the shared keys of the family: sets of one family and instance label (of different libraries, groups or
     * Modules) share its keys and discovery.
     */
    private StateGaugeFamily joinFamily() {
        if (family == null || keys == null || !keys.checkPrefix(owner, "gauge set " + family + " of " + ownerName,
                family)) {
            return null;
        }
        StateGaugeFamily f = store.joinGaugeFamily(family, instanceLabel, keys, owner, this);
        if (f == null) {
            MetricStore.configError(owner, ownerName + ": Zabbix family '" + family + "' of a gauge set with instance "
                    + "label '" + instanceLabel + "' is already used by " + store.familyHolder(family)
                    + ": no keys for it.");
        }
        return f;
    }

    /** @return the Zabbix family, or null */
    public String family() {
        return family;
    }

    public String instanceLabel() {
        return instanceLabel;
    }

    @Override
    public StateGaugeSet gauge(String otelName, String unit, String constLabels, String... getterPath) {
        return addGauge(otelName, unit, constLabels, getterPath, false);
    }

    @Override
    public StateGaugeSet optionalGauge(String otelName, String unit, String constLabels, String... getterPath) {
        return addGauge(otelName, unit, constLabels, getterPath, true);
    }

    private StateGaugeSet addGauge(String otelName, String unit, String constLabels, String[] getterPath,
                                   boolean optional) {
        try {
            declareGauge(otelName, unit, constLabels, getterPath, optional);
        } catch (IllegalArgumentException e) {
            MetricStore.configError(owner, ownerName + ": gauge set " + (family != null ? family : instanceLabel)
                    + ": " + e.getMessage() + " Gauge not added.");
        }
        return this;
    }

    private synchronized void declareGauge(String otelName, String unit, String constLabels, String[] path,
                                           boolean optional) {
        if (closed) {
            return;
        }
        if (path == null || path.length == 0) {
            throw new IllegalArgumentException("Getter path of gauge '" + otelName + "' is missing.");
        }
        for (String p : path) {
            if (p == null || p.isEmpty() || p.endsWith("()")) {
                throw new IllegalArgumentException("Getter path " + Arrays.toString(path) + " of gauge '" + otelName
                        + "' has a missing element or a method call (state gauges only read fields and getters).");
            }
        }
        String[][] consts = parseConstLabels(otelName, constLabels);
        String[] labelAttrs = new String[1 + consts[0].length];
        labelAttrs[0] = instanceLabel;
        System.arraycopy(consts[0], 0, labelAttrs, 1, consts[0].length);
        MetricDefinition def = new MetricDefinition(MetricKind.GAUGE, otelName, unit, null, labelAttrs);
        String stat = otelName.substring(otelName.lastIndexOf('.') + 1);
        String statName = stats.get(stat);
        if (statName != null && !statName.equals(otelName)) {
            throw new IllegalArgumentException("Gauge '" + otelName + "' has Zabbix stat '" + stat
                    + "' of gauge '" + statName + "' in the same set.");
        }
        for (StateGauge g : gauges) {
            if (g.metric.definition().otelName().equals(otelName) && Arrays.equals(g.constNames, consts[0])
                    && Arrays.equals(g.constValues, consts[1])) {
                throw new IllegalArgumentException("Gauge '" + otelName + "' with const labels "
                        + Arrays.toString(consts[1]) + " is already in the set.");
            }
        }
        StoredGauge metric = metrics.get(otelName);
        if (metric == null) {
            // Uncapped: the set bounds its instances by metrics.series.max.
            StoredMetric<?> m = store.declare(def, owner, Integer.MAX_VALUE);
            if (m == null) {
                return; // the store reported the clash
            }
            if (!(m instanceof StoredGauge)) {
                store.release(m);
                return;
            }
            metric = (StoredGauge) m;
            metrics.put(otelName, metric);
            if (declared != null) {
                declared.accept(def);
            }
        } else if (!metric.definition().equals(def)) {
            throw new IllegalArgumentException("Gauge '" + otelName + "' is declared as " + def
                    + " but already exists in the set as " + metric.definition() + ".");
        }
        gauges.add(new StateGauge(metric, stat, consts[0], consts[1], path.clone(), optional));
        if (statName == null) {
            stats.put(stat, otelName);
            if (shared != null && !store.gaugeFamilyStat(shared, stat, 1 + consts[0].length, owner)) {
                MetricStore.configError(owner, ownerName + ": gauge '" + otelName + "' gives Zabbix key '" + family
                        + "." + stat + "' " + (1 + consts[0].length) + " arguments, another gauge set of the family "
                        + "gives it another number: no key for it.");
            }
        }
    }

    /** @return {names, values} of {@code a=1,b=2}; null or empty gives none */
    private String[][] parseConstLabels(String otelName, String constLabels) {
        if (constLabels == null || constLabels.trim().isEmpty()) {
            return new String[][] { new String[0], new String[0] };
        }
        String[] pairs = constLabels.split(",", -1);
        String[] names = new String[pairs.length], values = new String[pairs.length];
        for (int i = 0; i < pairs.length; i++) {
            int eq = pairs[i].indexOf('=');
            String name = eq > 0 ? pairs[i].substring(0, eq).trim() : "";
            String value = eq > 0 ? pairs[i].substring(eq + 1).trim() : "";
            if (name.isEmpty() || value.isEmpty()) {
                throw new IllegalArgumentException("Const labels '" + constLabels + "' of gauge '" + otelName
                        + "' are not name=value pairs separated by commas.");
            }
            if (name.equals(instanceLabel)) {
                throw new IllegalArgumentException("Const label '" + name + "' of gauge '" + otelName
                        + "' is the instance label of the set.");
            }
            names[i] = name;
            values[i] = value;
        }
        return new String[][] { names, values };
    }

    /** Zabbix value: needs the instance and every const label value; an instance not live in this set gives null. */
    Object value(String stat, String[] args) {
        if (args == null || args.length == 0 || !liveNames.contains(args[0])) {
            return null;
        }
        String[] consts = Arrays.copyOfRange(args, 1, args.length);
        for (StateGauge g : gauges) {
            if (g.stat.equals(stat) && Arrays.equals(g.constValues, consts)) {
                return g.metric.value(args);
            }
        }
        return null;
    }

    @Override
    public void track(Object obj, String instance) {
        enqueue(obj, instance);
    }

    /**
     * Enqueues an object to be tracked by the next cycle (application thread: an atomic and a lock-free offer).
     *
     * @param name its instance name, taken with {@code toString()} by the collector, or null
     */
    public void enqueue(Object obj, Object name) {
        if (obj == null || closed || gauges.isEmpty()) {
            return; // a set with no gauge may never get a cycle to drain it
        }
        if (pending.incrementAndGet() > seriesMax) {
            pending.decrementAndGet();
            AgentDiagnostics.inc(AgentDiagnostics.STATE_DROPPED);
            queueFull = true;
            return;
        }
        queue.offer(new Pending(obj, name));
        if (closed) {
            queue.clear(); // close() ran between the check and the offer: no cycle will take it
        }
    }

    /** Logs the set's one drop warning (collector thread). */
    private void warnDropped(String why) {
        if (dropWarned.compareAndSet(false, true)) {
            log.warn("Gauge set {} of {}: {} ({} = {}): further objects are not tracked (counted in "
                    + "StateDropped).", family != null ? family : instanceLabel, ownerName, why,
                    store.seriesMaxName(), seriesMax);
        }
    }

    /** One collection cycle (a metric store observer): drops collected objects, tracks queued ones, reads gauges. */
    public void collect() {
        seriesMax = store.seriesMax();
        if (queueFull) {
            queueFull = false;
            warnDropped("more objects queued in one interval than its bound");
        }
        List<Pending> accepted;
        synchronized (this) {
            if (closed) {
                return;
            }
            for (Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
                Entry e = it.next();
                if (e.ref.get() == null) {
                    forget(e);
                    it.remove();
                }
            }
            accepted = drain();
        }
        // Instance names may be application objects: their toString() runs with no lock held.
        String[] bases = new String[accepted.size()];
        for (int i = 0; i < bases.length; i++) {
            bases[i] = baseName(accepted.get(i).obj, accepted.get(i).name);
        }
        List<Entry> live;
        synchronized (this) {
            if (closed) {
                return;
            }
            for (int i = 0; i < bases.length; i++) {
                entries.add(new Entry(accepted.get(i).obj, store.claimName(instanceLabel, bases[i], accepted.get(i).obj, family)));
            }
            live = new ArrayList<Entry>(entries);
        }
        List<String> names = new ArrayList<String>(live.size());
        for (Entry e : live) {
            Object obj = e.ref.get();
            if (obj == null) {
                removeSeries(e); // the entry goes next cycle
                continue;
            }
            names.add(e.name);
            for (StateGauge g : gauges) {
                Double v = read(obj, g.path);
                if (v != null && !(g.optional && v == -1)) {
                    g.metric.set(v, g.labels(e.name));
                } else {
                    g.metric.remove(g.labels(e.name));
                }
            }
        }
        liveNames = Collections.unmodifiableList(names);
        if (closed) {
            // Closed during the reads: remove what this cycle may have set after close() removed it.
            for (Entry e : live) {
                removeSeries(e);
            }
            liveNames = Collections.emptyList();
        }
    }

    /** @return the queued objects to track: not tracked yet, not repeated, within the bound (under this) */
    private List<Pending> drain() {
        int max = seriesMax;
        List<Pending> accepted = new ArrayList<Pending>();
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        Pending p;
        while ((p = queue.poll()) != null) {
            pending.decrementAndGet();
            if (!seen.add(p.obj) || tracked(p.obj)) {
                continue;
            }
            if (entries.size() + accepted.size() >= max) {
                AgentDiagnostics.inc(AgentDiagnostics.STATE_DROPPED);
                warnDropped("reached " + max + " live objects");
                continue;
            }
            accepted.add(p);
        }
        return accepted;
    }

    private boolean tracked(Object obj) {
        for (Entry e : entries) {
            if (e.ref.get() == obj) {
                return true;
            }
        }
        return false;
    }

    private static String baseName(Object obj, Object name) {
        String s = null;
        if (name != null) {
            try {
                s = name.toString();
            } catch (Throwable e) {
                // generated name
            }
        }
        if (s == null || s.isEmpty()) {
            String cls = obj.getClass().getSimpleName();
            s = (cls.isEmpty() ? obj.getClass().getName() : cls) + "@" + Integer.toHexString(System.identityHashCode(obj));
        }
        return s;
    }

    /** @return the value of a getter path as a gauge value, or null (not a number or boolean, a miss, a throw) */
    private Double read(Object obj, String[] path) {
        Object v;
        try {
            v = dyn.get(obj, path);
        } catch (Throwable e) {
            return null;
        }
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof Boolean) {
            return (Boolean) v ? 1.0 : 0.0;
        }
        return null;
    }

    private void removeSeries(Entry e) {
        for (StateGauge g : gauges) {
            g.metric.remove(g.labels(e.name));
        }
    }

    private void forget(Entry e) {
        removeSeries(e);
        store.releaseName(instanceLabel, e.name, family);
    }

    /** @return names of the live instances as of the last cycle */
    public List<String> instances() {
        return liveNames;
    }

    /**
     * Ends the set (Module stop): removes its entries and their series, gives up its metrics and names, and leaves
     * its family (the last member removes the family's keys). Idempotent.
     */
    public void close() {
        synchronized (this) {
            if (closed) {
                return;
            }
            closed = true;
            for (Entry e : entries) {
                forget(e);
            }
            entries.clear();
            liveNames = Collections.emptyList();
            for (StoredGauge m : metrics.values()) {
                store.release(m);
            }
            metrics.clear();
            if (shared != null) {
                store.leaveGaugeFamily(shared, this);
            }
        }
        queue.clear();
        pending.set(0);
    }
}
