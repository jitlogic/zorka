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

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import static com.jitlogic.zorka.core.AgentConfigProps.MODULES_PROP;

/**
 * Module side of an agent instance: catalogs, listeners and the current {@link ModuleRegistry}.
 */
public class ModuleManager {

    private static final Logger log = LoggerFactory.getLogger(ModuleManager.class);

    private final AgentInstance instance;
    private final List<ModuleCatalog> catalogs;
    private final List<ModuleListener> listeners = new CopyOnWriteArrayList<ModuleListener>();

    private volatile Supplier<List<ModuleCatalog>> extraCatalogs;
    private volatile ModuleRegistry registry;

    /**
     * @param catalogs built-in catalogs, in order
     */
    public ModuleManager(AgentInstance instance, List<ModuleCatalog> catalogs) {
        this.instance = instance;
        this.catalogs = Collections.unmodifiableList(new ArrayList<ModuleCatalog>(catalogs));
    }

    /** @return the current registry, or null (not started, or stopped) */
    public ModuleRegistry registry() {
        return registry;
    }

    /** Catalogs read at each registry build, after the built-in ones. */
    public void setExtraCatalogs(Supplier<List<ModuleCatalog>> extraCatalogs) {
        this.extraCatalogs = extraCatalogs;
    }

    public void addListener(ModuleListener listener) {
        listeners.add(listener);
    }

    /**
     * Stops the current registry (if any), builds a new one, publishes it, then creates the Modules listed in
     * {@code modules}, in order.
     */
    public void start() {
        stop();

        List<ModuleCatalog> all = new ArrayList<ModuleCatalog>(catalogs);
        Supplier<List<ModuleCatalog>> extra = extraCatalogs;
        if (extra != null) {
            try {
                List<ModuleCatalog> lst = extra.get();
                if (lst != null) {
                    all.addAll(lst);
                }
            } catch (Throwable e) {
                log.error("Error reading extra module catalogs", e);
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            }
        }

        ModuleRegistry r = new ModuleRegistry(instance, all, listeners);
        registry = r;

        AgentConfig config = instance.getConfig();
        for (String listed : config.listCfg(MODULES_PROP)) {
            String id = r.resolve(listed);
            if (r.entry(id) == null) {
                log.error("Unknown module in '" + config.nameOf(MODULES_PROP) + "': " + id);
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
                continue;
            }
            try {
                r.create(id);
            } catch (ModuleException e) {
                // Already logged and counted by the registry.
            }
        }
    }

    /** Stops the current registry, if any; afterwards {@link #registry()} is null. */
    public void stop() {
        ModuleRegistry r = registry;
        registry = null;
        if (r != null) {
            r.stop();
        }
    }

    /**
     * Fires Module Triggers matching a class being loaded. Lock-free and allocation-free unless a pending trigger
     * prefix matches.
     *
     * @param className dotted class name
     */
    public void probe(String className) {
        ModuleRegistry r = registry;
        if (r != null) {
            r.probe(className);
        }
    }

    /**
     * Fires the Module Triggers of classes that are loaded already, as if each was being loaded now.
     */
    public void replayTriggers(Class<?>[] loaded) {
        for (Class<?> c : loaded) {
            probe(c.getName());
        }
    }
}
