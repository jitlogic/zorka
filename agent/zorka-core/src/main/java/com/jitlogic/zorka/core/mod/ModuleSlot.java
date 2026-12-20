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

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One Module of a {@link ModuleRegistry}: its catalog entry, source catalog, context, instance and stop actions.
 */
public class ModuleSlot {

    private static final Logger log = LoggerFactory.getLogger(ModuleSlot.class);

    private final String id;
    private final ModuleCatalog.Entry entry;
    private final ModuleCatalog catalog;
    private ModuleContextImpl context;
    private ModuleFaults faults;
    private volatile AgentModule module;

    private final Map<String, ProbeGroupImpl> groups = new LinkedHashMap<String, ProbeGroupImpl>();

    private final List<MetricDeclaration> metrics = new ArrayList<MetricDeclaration>();

    private final List<GaugeSetDeclaration> gaugeSets = new ArrayList<GaugeSetDeclaration>();

    private final List<AutoCloseable> onStop = new ArrayList<AutoCloseable>();
    private boolean stopping;
    private boolean stopped;

    public ModuleSlot(ModuleCatalog.Entry entry, ModuleCatalog catalog) {
        this.id = entry.id();
        this.entry = entry;
        this.catalog = catalog;
    }

    public String id() {
        return id;
    }

    public ModuleCatalog.Entry entry() {
        return entry;
    }

    /** @return the catalog the entry comes from */
    public ModuleCatalog catalog() {
        return catalog;
    }

    public ModuleContextImpl context() {
        return context;
    }

    /** Records a declared group, unless this Module declared one of that name before; returns the one that counts. */
    synchronized ProbeGroupImpl declareGroup(ProbeGroupImpl group) {
        ProbeGroupImpl known = groups.get(group.name());
        if (known != null) {
            return known;
        }
        groups.put(group.name(), group);
        return group;
    }

    /** @return the Probe Groups this Module declared, in declaration order, one per name (a copy) */
    public synchronized List<ProbeGroupImpl> groups() {
        return new ArrayList<ProbeGroupImpl>(groups.values());
    }

    /** Records a metric this Module declared (not an inert one). */
    synchronized void declareMetric(MetricDeclaration declaration) {
        metrics.add(declaration);
    }

    /** @return the metrics this Module declared, in declaration order (a copy) */
    public synchronized List<MetricDeclaration> metrics() {
        return new ArrayList<MetricDeclaration>(metrics);
    }

    /** Records a gauge set this Module declared (not an inert one). */
    synchronized void declareGaugeSet(GaugeSetDeclaration declaration) {
        gaugeSets.add(declaration);
    }

    /** @return the gauge sets this Module declared, in declaration order (a copy) */
    public synchronized List<GaugeSetDeclaration> gaugeSets() {
        return new ArrayList<GaugeSetDeclaration>(gaugeSets);
    }

    /** @return the Module, or null while it is being created or when its creation failed */
    public AgentModule module() {
        return module;
    }

    /** @return error accounting of this Module (set before its factory runs) */
    public ModuleFaults faults() {
        return faults;
    }

    void setFaults(ModuleFaults faults) {
        this.faults = faults;
    }

    void setContext(ModuleContextImpl context) {
        this.context = context;
    }

    void setModule(AgentModule module) {
        this.module = module;
    }

    /**
     * Registers a stop action. After the slot stopped, the action runs at once.
     */
    public void onStop(AutoCloseable action) {
        synchronized (this) {
            if (!stopped) {
                onStop.add(action);
                return;
            }
        }
        close(action);
    }

    /**
     * Stops this Module: {@link AgentModule#stop()}, then the stop actions in reverse order of registration.
     * Errors are logged and the remaining steps still run. Stopping twice does nothing.
     */
    public void stop() {
        synchronized (this) {
            if (stopping) {
                return;
            }
            stopping = true;
        }
        AgentModule m = module;
        if (m != null) {
            try {
                m.stop();
            } catch (Throwable e) {
                log.error("Error stopping module " + id, e);
            }
        }
        runStopActions();
    }

    /** Marks the slot stopped and runs the stop actions registered so far, last first. */
    void runStopActions() {
        List<AutoCloseable> actions;
        synchronized (this) {
            if (stopped) {
                return;
            }
            stopping = true;
            stopped = true;
            actions = new ArrayList<AutoCloseable>(onStop);
            onStop.clear();
        }
        for (int i = actions.size() - 1; i >= 0; i--) {
            close(actions.get(i));
        }
    }

    private void close(AutoCloseable action) {
        try {
            action.close();
        } catch (Throwable e) {
            log.error("Error in stop action of module " + id, e);
        }
    }

    @Override
    public String toString() {
        return id;
    }
}
