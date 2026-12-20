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
package com.jitlogic.zorka.core.mod;

import com.jitlogic.zorka.api.CallMetric;
import com.jitlogic.zorka.api.CounterMetric;
import com.jitlogic.zorka.api.GaugeMetric;
import com.jitlogic.zorka.api.GaugeSet;
import com.jitlogic.zorka.api.Metrics;
import com.jitlogic.zorka.core.dyn.DynImpl;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.metrics.InertMetrics;
import com.jitlogic.zorka.core.metrics.MetricDefinition;
import com.jitlogic.zorka.core.metrics.MetricKind;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.metrics.StateGaugeSet;
import com.jitlogic.zorka.core.metrics.StoredMetric;

/**
 * Declares the metrics of one Module (or of one Probe Group of it) in the agent's {@link MetricStore}. What a
 * declaration holds is released when the Module stops. A disabled group (read at each declaration) and every
 * declaration error give the inert handle.
 */
final class SlotMetrics implements Metrics {

    private final ModuleRegistry registry;
    private final ModuleSlot slot;
    /** The Probe Group the metrics belong to, or null for those of the Module. */
    private final ProbeGroupImpl group;

    SlotMetrics(ModuleRegistry registry, ModuleSlot slot, ProbeGroupImpl group) {
        this.registry = registry;
        this.slot = slot;
        this.group = group;
    }

    private boolean off() {
        return group != null && !group.enabled();
    }

    @Override
    public CallMetric call(String otelName, String unit, String zabbixFamily, String... labelAttrs) {
        StoredMetric<?> m = declare(MetricKind.CALL, otelName, unit, zabbixFamily, labelAttrs);
        return m != null ? (CallMetric) m : InertMetrics.INSTANCE;
    }

    @Override
    public CounterMetric counter(String otelName, String unit, String zabbixFamily, String... labelAttrs) {
        StoredMetric<?> m = declare(MetricKind.COUNTER, otelName, unit, zabbixFamily, labelAttrs);
        return m != null ? (CounterMetric) m : InertMetrics.INSTANCE;
    }

    @Override
    public GaugeMetric gauge(String otelName, String unit, String zabbixFamily, String... labelAttrs) {
        StoredMetric<?> m = declare(MetricKind.GAUGE, otelName, unit, zabbixFamily, labelAttrs);
        return m != null ? (GaugeMetric) m : InertMetrics.INSTANCE;
    }

    private StoredMetric<?> declare(MetricKind kind, String otelName, String unit, String zabbixFamily,
                                    String[] labelAttrs) {
        if (off()) {
            return null;
        }
        final MetricStore store = registry.metricStore();
        Extension owner = slot.faults().extension();
        MetricDefinition def;
        try {
            def = new MetricDefinition(kind, otelName, unit, zabbixFamily, labelAttrs);
        } catch (IllegalArgumentException e) {
            MetricStore.configError(owner, "Module " + slot.id() + ": " + e.getMessage());
            return null;
        }
        final StoredMetric<?> m = store.declare(def, owner);
        if (m == null) {
            return null;
        }
        slot.declareMetric(new MetricDeclaration(def, group != null ? group.name() : null));
        slot.onStop(new AutoCloseable() {
            @Override
            public void close() {
                store.release(m);
            }
        });
        return m;
    }

    @Override
    public void onCollect(Runnable observer) {
        if (observer == null) {
            throw new NullPointerException("observer");
        }
        if (off()) {
            return;
        }
        final MetricStore.Registration registration = registry.metricStore().onCollect(slot.faults().guard(observer));
        slot.onStop(registration);
    }

    @Override
    public GaugeSet gaugeSet(String zabbixFamily, String instanceLabel) {
        if (off()) {
            return InertMetrics.GAUGE_SET;
        }
        if (instanceLabel == null || instanceLabel.trim().isEmpty()) {
            MetricStore.configError(slot.faults().extension(), "Module " + slot.id()
                    + ": instance label of gauge set '" + zabbixFamily + "' is missing.");
            return InertMetrics.GAUGE_SET;
        }
        final String groupName = group != null ? group.name() : null;
        final StateGaugeSet set = new StateGaugeSet(registry.metricStore(), registry.zabbixKeys(), zabbixFamily,
                instanceLabel, slot.faults().extension(), "Module " + slot.id(), DynImpl.instance(),
                def -> slot.declareMetric(new MetricDeclaration(def, groupName)));
        slot.declareGaugeSet(new GaugeSetDeclaration(set.family(), instanceLabel, groupName));
        // Stop actions run last first: the observer goes before the set closes.
        slot.onStop(set::close);
        slot.onStop(registry.metricStore().onCollect(slot.faults().guard(set::collect)));
        return set;
    }
}
