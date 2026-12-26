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
import com.jitlogic.zorka.api.Jmx;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.api.Tracer;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.LegacyConfig;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionCatalog;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.metrics.MetricStore;
import com.jitlogic.zorka.core.spy.SpyClassTransformer;
import com.jitlogic.zorka.core.spy.SpyLib;

import static com.jitlogic.zorka.core.AgentConfigProps.MODULES_AUTO_DVAL;
import static com.jitlogic.zorka.core.AgentConfigProps.MODULES_AUTO_PROP;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * Modules of one agent (re)start: catalog entries, created Modules (slots, in creation order), failed ids and
 * Module Triggers. Creation, slow-path probing and stop run under one reentrant lock.
 *
 * <p>Code holding the {@code AgentInstance} monitor must never call into the registry under its lock: Module
 * constructors run under the registry lock and may call synchronized {@code AgentInstance} getters.</p>
 *
 * <p>Module Triggers that fire while a Module is being created (a class load inside a constructor) are queued and
 * run when the outermost creation returns, still under the lock, so that only a real {@code require} cycle is
 * reported as a cycle. The class whose load fired a queued Trigger is transformed before the queued Module exists:
 * Module constructors never load application classes, so that class is an agent or JDK class, not an
 * instrumentation target. That holds for the constructor's own loads; classes that other threads define meanwhile
 * are recorded by the class transformer from the begin to the end of the outermost creation, and retransformed once
 * loaded when a definition registered in it matches them.</p>
 */
public class ModuleRegistry {

    private static final Logger log = LoggerFactory.getLogger(ModuleRegistry.class);

    private final AgentInstance instance;
    private final List<ModuleListener> listeners;

    /** Entries by id, first catalog wins; immutable after construction. */
    private final Map<String, ModuleCatalog.Entry> entries = new LinkedHashMap<String, ModuleCatalog.Entry>();
    private final Map<String, ModuleCatalog> sources = new HashMap<String, ModuleCatalog>();
    /** Entries by Module class name, first entry wins; immutable after construction. */
    private final Map<String, ModuleCatalog.Entry> byClassName = new HashMap<String, ModuleCatalog.Entry>();

    /** Valid aliases (old id to new id), first catalog wins; immutable after construction. */
    private final Map<String, String> aliases = new LinkedHashMap<String, String>();
    /** Old ids already warned about (guarded by itself). */
    private final Set<String> warnedAliases = new HashSet<String>();

    /** The shape of a Module id, as of {@code ModuleCatalog.Entry}. */
    private static final Pattern ID = Pattern.compile("[a-z0-9]+([./_-][a-z0-9]+)*");

    private final ReentrantLock lock = new ReentrantLock();

    /** Created Modules by id: read without the lock. */
    private final Map<String, ModuleSlot> created = new ConcurrentHashMap<String, ModuleSlot>();
    /** Created Modules in creation order (guarded by lock). */
    private final List<ModuleSlot> order = new ArrayList<ModuleSlot>();
    /** Ids that failed (guarded by lock). */
    private final Set<String> failed = new HashSet<String>();
    /** Ids being created, outermost first (guarded by lock). */
    private final List<String> creating = new ArrayList<String>();

    /** Ids of Trigger-driven creations that arrived during a creation, in match order (guarded by lock). */
    private final Set<String> queued = new LinkedHashSet<String>();

    /** Probe Group names declared so far: name to optional, and the Module that declared it first (guarded by itself). */
    private final Map<String, Boolean> groupKinds = new HashMap<String, Boolean>();
    private final Map<String, String> groupDeclarers = new HashMap<String, String>();

    private volatile boolean stopped;

    private static final String[] NO_PREFIXES = new String[0];

    /** Pending Module Triggers: class name prefix to Module ids (guarded by lock). */
    private final TreeMap<String, List<String>> triggers = new TreeMap<String, List<String>>();
    /** Snapshot of the prefixes in {@link #triggers}, read without the lock by {@link #probe(String)}. */
    private volatile String[] pending = NO_PREFIXES;

    private final ModuleConfig configView;
    private final Map<String, String> agentAttrs;
    private final SpyLib spyLib;
    private final SpyClassTransformer transformer;
    private final Tracer tracerLib;
    private final Jmx jmxLib;
    private final MetricStore metricStore;
    private final ZabbixKeyRegistry zabbixKeys;

    /**
     * Builds a registry. Resolves the agent libraries (which takes the {@code AgentInstance} monitor), so it must
     * not be called under the lock of another registry.
     *
     * @param catalogs  built-in catalogs, then Extension catalogs
     * @param listeners notified of created Modules and of stop
     */
    public ModuleRegistry(AgentInstance instance, List<ModuleCatalog> catalogs, List<ModuleListener> listeners) {
        this.instance = instance;
        this.listeners = listeners;

        AgentConfig config = instance.getConfig();
        this.configView = new AgentConfigView(config);
        this.agentAttrs = buildAgentAttrs(config);

        // Spy lib first: the tracer lib type depends on the tracer created via the class transformer.
        this.spyLib = instance.getSpyLib();
        this.transformer = instance.getClassTransformer();
        this.tracerLib = instance.getTracerLib();
        this.jmxLib = instance.getJmxLib();
        this.metricStore = instance.getMetricStore();
        this.zabbixKeys = instance.getZabbixKeyRegistry();

        for (ModuleCatalog catalog : catalogs) {
            addCatalog(catalog);
        }
        for (ModuleCatalog catalog : catalogs) {
            addAliases(catalog);
        }

        if (config.boolCfg(MODULES_AUTO_PROP, MODULES_AUTO_DVAL)) {
            buildTriggers(config);
        }
    }

    /** Catalog triggers, then {@code auto.<prefix> = <module id>} rules (replacing a prefix's ids). */
    private void buildTriggers(AgentConfig config) {
        for (ModuleCatalog.Entry e : entries.values()) {
            for (String prefix : e.triggers()) {
                List<String> ids = triggers.get(prefix);
                if (ids == null) {
                    ids = new ArrayList<String>();
                    triggers.put(prefix, ids);
                }
                if (!ids.contains(e.id())) {
                    ids.add(e.id());
                }
            }
        }

        for (String key : new TreeSet<String>(config.getProperties().stringPropertyNames())) {
            if (!key.startsWith("auto.")) {
                continue;
            }
            String prefix = key.substring(5);
            String id = config.stringCfg(key, "");
            if (LegacyConfig.isLegacyRule(id)) {
                continue; // warned about by LegacyConfig
            }
            id = resolve(id);
            if (prefix.isEmpty() || !entries.containsKey(id)) {
                log.error("Invalid module trigger rule '" + config.nameOf(key) + " = " + id
                        + "': unknown module or empty prefix.");
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
                continue;
            }
            List<String> ids = new ArrayList<String>();
            ids.add(id);
            triggers.put(prefix, ids);
        }

        pending = triggers.keySet().toArray(new String[0]);
    }

    private void addCatalog(ModuleCatalog catalog) {
        List<ModuleCatalog.Entry> list;
        try {
            list = catalog.entries();
        } catch (Throwable e) {
            log.error("Error reading module catalog " + catalog, e);
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            return;
        }
        for (ModuleCatalog.Entry e : list) {
            if (entries.containsKey(e.id())) {
                log.error("Duplicate module id '" + e.id() + "' in catalog " + catalog + ": entry ignored.");
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
                continue;
            }
            entries.put(e.id(), e);
            sources.put(e.id(), catalog);
            if (!byClassName.containsKey(e.className())) {
                byClassName.put(e.className(), e);
            }
        }
    }

    /** Collects the aliases of a catalog; each one that cannot hold is logged, counted and ignored. */
    private void addAliases(ModuleCatalog catalog) {
        Map<String, String> declared;
        try {
            declared = catalog.aliases();
        } catch (Throwable e) {
            log.error("Error reading module aliases of catalog " + catalog, e);
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            return;
        }
        if (declared == null) {
            return;
        }
        for (Map.Entry<String, String> a : new ArrayList<Map.Entry<String, String>>(declared.entrySet())) {
            String old = a.getKey(), id = a.getValue();
            String problem = null;
            if (old == null || !ID.matcher(old).matches()) {
                problem = "malformed old id";
            } else if (entries.containsKey(old)) {
                problem = "old id is a module id";
            } else if (aliases.containsKey(old)) {
                problem = "old id is already an alias";
            } else if (id == null || !entries.containsKey(id)) {
                problem = "'" + id + "' is not a module id";
            }
            if (problem != null) {
                log.error("Invalid module alias '" + old + "' -> '" + id + "' in catalog " + catalog
                        + ": " + problem + ", alias ignored.");
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
                continue;
            }
            aliases.put(old, id);
        }
    }

    /**
     * Resolves a Module id named by the configuration ({@code modules}, {@code auto.<prefix>}): the id of the Module
     * that replaced an old id, with one WARN per old id and registry; any other id as it is.
     */
    public String resolve(String id) {
        String now = aliases.get(id);
        if (now == null) {
            return id;
        }
        boolean first;
        synchronized (warnedAliases) {
            first = warnedAliases.add(id);
        }
        if (first) {
            log.warn("Module id '" + id + "' is obsolete, using '" + now + "'");
        }
        return now;
    }

    private static Map<String, String> buildAgentAttrs(AgentConfig config) {
        Map<String, String> attrs = new HashMap<String, String>(config.mapCfg("agent.attrs"));
        String name = ManagementFactory.getRuntimeMXBean().getName();
        int ix = name.indexOf('@');
        if (!attrs.containsKey("process.pid")) {
            attrs.put("process.pid", ix > 0 ? name.substring(0, ix) : name);
        }
        if (!attrs.containsKey("host.name")) {
            attrs.put("host.name", ix > 0 ? name.substring(ix + 1) : "localhost");
        }
        return Collections.unmodifiableMap(attrs);
    }

    /** @return the catalog entry of a Module id, or null when no catalog has it */
    public ModuleCatalog.Entry entry(String id) {
        return entries.get(id);
    }

    /**
     * Returns the Module of the given id, creating it (and, depth first, what it requires) when it does not exist.
     *
     * @throws ModuleException when the id is unknown, failed, part of a cycle, or the registry is stopped
     */
    public AgentModule create(String id) {
        ModuleSlot slot = created.get(id);
        if (slot != null && !stopped) {
            return slot.module();
        }
        lock.lock();
        try {
            return createOuter(id);
        } finally {
            lock.unlock();
        }
    }

    /** Creates a Module (lock held); when the outermost creation returns, runs the queued Trigger creations. */
    private AgentModule createOuter(String id) {
        try {
            return doCreate(id);
        } finally {
            if (creating.isEmpty()) {
                runQueued();
            }
        }
    }

    /**
     * Returns the Module whose catalog entry names the given class, creating it when it does not exist.
     *
     * @throws ModuleException as {@link #create(String)}
     */
    public <T extends AgentModule> T require(Class<T> moduleClass) {
        ModuleCatalog.Entry e = byClassName.get(moduleClass.getName());
        if (e == null) {
            throw new ModuleException("No module of class " + moduleClass.getName() + " in module catalogs");
        }
        return moduleClass.cast(create(e.id()));
    }

    /** @return the created Module whose entry names this class, or null; never creates */
    public <T extends AgentModule> T get(Class<T> moduleClass) {
        ModuleCatalog.Entry e = byClassName.get(moduleClass.getName());
        AgentModule m = e != null ? get(e.id()) : null;
        return m != null ? moduleClass.cast(m) : null;
    }

    /** @return the created Module of this id, or null; never creates */
    public AgentModule get(String id) {
        ModuleSlot slot = created.get(id);
        return slot != null ? slot.module() : null;
    }

    /** @return ids of created Modules, in creation order (a copy) */
    public List<String> ids() {
        lock.lock();
        try {
            List<String> ids = new ArrayList<String>(order.size());
            for (ModuleSlot s : order) {
                ids.add(s.id());
            }
            return ids;
        } finally {
            lock.unlock();
        }
    }

    /** @return ids of Modules whose creation failed; they stay failed until the next registry (a copy) */
    public Set<String> failedIds() {
        lock.lock();
        try {
            return new HashSet<String>(failed);
        } finally {
            lock.unlock();
        }
    }

    /** @return slots of created Modules, in creation order (a copy) */
    public List<ModuleSlot> slots() {
        lock.lock();
        try {
            return new ArrayList<ModuleSlot>(order);
        } finally {
            lock.unlock();
        }
    }

    private AgentModule doCreate(String id) {
        if (stopped) {
            throw new ModuleException("Module registry is stopped: cannot create module " + id);
        }
        ModuleSlot existing = created.get(id);
        if (existing != null) {
            return existing.module();
        }
        ModuleCatalog.Entry entry = entries.get(id);
        if (entry == null) {
            throw new ModuleException("Unknown module: " + id);
        }
        if (failed.contains(id)) {
            throw new ModuleException("Module " + id + " failed to start");
        }
        if (creating.contains(id)) {
            StringBuilder path = new StringBuilder();
            for (String c : creating.subList(creating.indexOf(id), creating.size())) {
                path.append(c).append(" -> ");
            }
            throw new ModuleException("Module dependency cycle: " + path.append(id));
        }

        ModuleCatalog source = sources.get(id);
        Extension extension = source instanceof ExtensionCatalog ? ((ExtensionCatalog) source).extension() : null;
        if (extension != null && extension.isTripped()) {
            // Not counted: the trip was. Marked failed so that its triggers stop firing until the next registry.
            failed.add(id);
            log.warn("Module " + id + " not created: extension " + extension.id() + " tripped.");
            throw new ModuleException("Cannot create module " + id + ": extension " + extension.id() + " tripped");
        }
        ModuleSlot slot = new ModuleSlot(entry, source);
        slot.setFaults(new ModuleFaults(id, extension));
        slot.setContext(newContext(slot));
        AgentModule module;
        if (creating.isEmpty()) {
            transformer.beginModuleStart();
        }
        creating.add(id);
        try {
            module = entry.factory().create(slot.context());
            if (module == null) {
                throw new ModuleException("factory returned null");
            }
            if (!entry.className().equals(module.getClass().getName())) {
                throw new ModuleException("created " + module.getClass().getName()
                        + " but catalog entry names " + entry.className());
            }
        } catch (Throwable e) {
            failed.add(id);
            log.error("Error creating module " + id, e);
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            if (extension != null) {
                extension.configError();
            }
            slot.runStopActions();
            throw new ModuleException("Cannot create module " + id + ": " + e.getMessage(), e);
        } finally {
            creating.remove(creating.size() - 1);
            if (creating.isEmpty()) {
                transformer.endModuleStart();
            }
        }

        slot.setModule(module);
        order.add(slot);
        created.put(id, slot);
        log.info("Module created: " + id);

        for (ModuleListener l : listeners) {
            try {
                l.created(slot);
            } catch (Throwable e) {
                log.error("Error in module listener " + l + " (created " + id + ")", e);
            }
        }

        return module;
    }

    /**
     * Fixes whether a Probe Group name is optional, on its first declaration in this registry.
     *
     * @throws ModuleException when the name was declared with the other kind
     */
    void declareGroup(String name, boolean optional, String moduleId) {
        synchronized (groupKinds) {
            Boolean known = groupKinds.get(name);
            if (known == null) {
                groupKinds.put(name, optional);
                groupDeclarers.put(name, moduleId);
            } else if (known != optional) {
                throw new ModuleException("Probe Group '" + name + "' declared as "
                        + (optional ? "optional" : "not optional") + " by " + moduleId + ", but as "
                        + (known ? "optional" : "not optional") + " by " + groupDeclarers.get(name));
            }
        }
    }

    /** Creates the context of a new Module. */
    protected ModuleContextImpl newContext(ModuleSlot slot) {
        return new ModuleContextImpl(this, slot);
    }

    /**
     * Stops all created Modules in reverse creation order, then notifies listeners. Errors are logged and the
     * remaining Modules still stop. After stop, nothing can be created. Stopping twice does nothing.
     */
    public void stop() {
        lock.lock();
        try {
            if (stopped) {
                return;
            }
            stopped = true;
            pending = NO_PREFIXES;
            queued.clear();
            for (int i = order.size() - 1; i >= 0; i--) {
                ModuleSlot slot = order.get(i);
                try {
                    slot.stop();
                } catch (Throwable e) {
                    log.error("Error stopping module " + slot.id(), e);
                }
            }
        } finally {
            lock.unlock();
        }
        for (ModuleListener l : listeners) {
            try {
                l.stopped(this);
            } catch (Throwable e) {
                log.error("Error in module listener " + l + " (stopped)", e);
            }
        }
    }

    /** @return errors of created Modules that have any, by Module id in creation order */
    public Map<String, Long> moduleErrors() {
        Map<String, Long> rslt = new LinkedHashMap<String, Long>();
        for (ModuleSlot slot : slots()) {
            long n = slot.faults().errors();
            if (n > 0) {
                rslt.put(slot.id(), n);
            }
        }
        return rslt;
    }

    /**
     * Stops the Modules of one Extension (a tripped one) in reverse creation order; the registry stays usable and
     * its later {@link #stop()} does not stop them again.
     */
    public void stop(Extension extension) {
        lock.lock();
        try {
            for (int i = order.size() - 1; i >= 0; i--) {
                ModuleSlot slot = order.get(i);
                if (slot.faults().extension() == extension) {
                    try {
                        slot.stop();
                    } catch (Throwable e) {
                        log.error("Error stopping module " + slot.id(), e);
                    }
                }
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Fires Module Triggers for a class being loaded. During a creation the matching Modules are queued and
     * created when the outermost creation returns (see the class description).
     *
     * @param className dotted class name
     */
    public void probe(String className) {
        String[] prefixes = pending;
        for (String prefix : prefixes) {
            if (className.startsWith(prefix)) {
                fireTriggers(className);
                return;
            }
        }
    }

    private void fireTriggers(String className) {
        lock.lock();
        try {
            if (stopped) {
                return;
            }
            List<String> ids = new ArrayList<String>();
            for (Map.Entry<String, List<String>> e : triggers.entrySet()) {
                if (className.startsWith(e.getKey())) {
                    for (String id : e.getValue()) {
                        if (!ids.contains(id)) {
                            ids.add(id);
                        }
                    }
                }
            }
            boolean nested = !creating.isEmpty();
            for (String id : ids) {
                if (created.containsKey(id) || failed.contains(id) || creating.contains(id)) {
                    continue;
                }
                if (nested) {
                    queued.add(id);
                    continue;
                }
                try {
                    doCreate(id);
                } catch (ModuleException e) {
                    // Already logged and counted.
                }
            }
            if (!nested) {
                runQueued();
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Creates the queued Modules (lock held, nothing being created). Constructors that fire Triggers add to the
     * queue, which this loop picks up; it never recurses.
     */
    private void runQueued() {
        while (!queued.isEmpty()) {
            Iterator<String> it = queued.iterator();
            String id = it.next();
            it.remove();
            if (stopped) {
                queued.clear();
                break;
            }
            if (created.containsKey(id) || failed.contains(id)) {
                continue;
            }
            try {
                doCreate(id);
            } catch (ModuleException e) {
                // Already logged and counted.
            }
        }
        pruneTriggers();
    }

    private void pruneTriggers() {
        boolean changed = false;
        for (Iterator<List<String>> it = triggers.values().iterator(); it.hasNext(); ) {
            if (allDone(it.next())) {
                it.remove();
                changed = true;
            }
        }
        if (changed && !stopped) {
            pending = triggers.keySet().toArray(new String[0]);
        }
    }

    private boolean allDone(List<String> ids) {
        for (String id : ids) {
            if (!created.containsKey(id) && !failed.contains(id)) {
                return false;
            }
        }
        return true;
    }

    public boolean isStopped() {
        return stopped;
    }

    ModuleConfig configView() {
        return configView;
    }

    Map<String, String> agentAttrs() {
        return agentAttrs;
    }

    SpyLib spyLib() {
        return spyLib;
    }

    MetricStore metricStore() {
        return metricStore;
    }

    ZabbixKeyRegistry zabbixKeys() {
        return zabbixKeys;
    }

    Tracer tracerLib() {
        return tracerLib;
    }

    Jmx jmxLib() {
        return jmxLib;
    }

    AgentInstance agentInstance() {
        return instance;
    }
}
