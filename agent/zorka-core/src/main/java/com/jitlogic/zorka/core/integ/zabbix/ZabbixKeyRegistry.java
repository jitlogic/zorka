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

package com.jitlogic.zorka.core.integ.zabbix;

import com.jitlogic.zorka.api.ZabbixKey;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zabbix Keys of the agent: public methods annotated with {@link ZabbixKey} of core libs (registered for the life
 * of the JVM) and of Modules (dropped when the Module Registry stops), and keys answered by a
 * {@link ZabbixKeyFunction} (the family keys of declared metrics; removed one by one). Thread safe: Modules register from
 * transformer threads while requests read.
 */
public class ZabbixKeyRegistry {

    private static final Logger log = LoggerFactory.getLogger(ZabbixKeyRegistry.class);

    public static final String CORE = "core";

    private final ConcurrentHashMap<String, ZabbixKeyInfo> keys = new ConcurrentHashMap<String, ZabbixKeyInfo>();

    /** Registers the keys of a core lib. */
    public void registerCore(Object target) {
        register(CORE, target, null);
    }

    /** Registers the keys of a built-in Module. */
    public void registerModule(String moduleId, Object module) {
        registerModule(moduleId, module, null);
    }

    /**
     * Registers the keys of a Module. Keys of an Extension Module must start with {@code <extId>.} and may not take
     * a name already registered; a built-in Module's key replaces an Extension's key of the same name. Refused keys
     * are logged and counted in {@code CONFIG_ERRORS} and the Extension's configuration errors.
     *
     * @param faults the Module's error accounting (calls of an Extension Module's keys are counted), or null
     */
    public void registerModule(String moduleId, Object module, ModuleFaults faults) {
        register(moduleId, module, faults != null && faults.extension() != null ? faults : null);
    }

    /** Removes every key that is not a core key. */
    public void dropModuleKeys() {
        for (Iterator<ZabbixKeyInfo> it = keys.values().iterator(); it.hasNext(); ) {
            if (!CORE.equals(it.next().owner())) {
                it.remove();
            }
        }
    }

    /**
     * Registers a key answered by a function, under the rules of Module keys: an Extension's key must start with
     * {@code <extId>.}, a built-in key replaces an Extension's key of the same name, and no other key is replaced.
     *
     * @param ext     the owning Extension, or null for a built-in owner
     * @param owner   what owns the key (logs; never {@value #CORE}: {@link #dropModuleKeys()} drops it)
     * @param maxArgs the most arguments accepted, -1 for any number
     * @return the registered key (pass it to {@link #remove}), or null when it was refused
     */
    public ZabbixKeyInfo register(Extension ext, String owner, String key, ZabbixKeyFunction function, int maxArgs) {
        if (!checkPrefix(ext, owner, key)) {
            return null;
        }
        ZabbixKeyInfo info = new ZabbixKeyInfo(key, owner, function, ext, maxArgs);
        return put(info, ext, "function") ? info : null;
    }

    /**
     * Removes a key registered by {@link #register}: only while that very key holds its name, so a key that
     * replaced or refused it stays.
     *
     * @return true when it was removed
     */
    public boolean remove(ZabbixKeyInfo info) {
        return keys.remove(info.name(), info);
    }

    /**
     * The Extension prefix rule: names of an Extension's keys start with {@code <extId>.}. A refused name is logged and
     * counted in {@code CONFIG_ERRORS} and the Extension's configuration errors.
     *
     * @param ext the Extension, or null (built-in: any name)
     * @return true when the name may be used
     */
    public boolean checkPrefix(Extension ext, String owner, String name) {
        if (ext == null || name.startsWith(ext.id() + ".")) {
            return true;
        }
        log.error("Zabbix key '{}' of {} refused: keys of extension {} must start with '{}.'.", name, owner,
                ext.id(), ext.id());
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        configError(ext);
        return false;
    }

    /** @return the key or null */
    public ZabbixKeyInfo lookup(String name) {
        return keys.get(name);
    }

    /** @return sorted names of all keys */
    public Set<String> names() {
        return new TreeSet<String>(keys.keySet());
    }


    private void register(String owner, Object target, ModuleFaults faults) {
        Extension ext = faults != null ? faults.extension() : null;
        Map<String, List<Method>> byName = new LinkedHashMap<String, List<Method>>();
        Set<String> seen = new HashSet<String>();

        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.isBridge() || m.isSynthetic()) {
                    continue;
                }
                // A method overridden in a subclass is judged there only (annotated or not).
                if (!seen.add(signature(m))) {
                    continue;
                }
                ZabbixKey ann = m.getAnnotation(ZabbixKey.class);
                if (ann == null) {
                    continue;
                }
                String problem = check(ann.value(), m);
                if (problem != null) {
                    reject(owner, target, m, problem);
                    configError(ext);
                    continue;
                }
                List<Method> lst = byName.get(ann.value());
                if (lst == null) {
                    lst = new ArrayList<Method>();
                    byName.put(ann.value(), lst);
                }
                lst.add(m);
            }
        }

        for (Map.Entry<String, List<Method>> e : byName.entrySet()) {
            String name = e.getKey();
            if (e.getValue().size() > 1) {
                log.error("Zabbix key '{}' is defined by more than one method of {}: ignored.", name,
                        target.getClass().getName());
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
                configError(ext);
                continue;
            }
            if (!checkPrefix(ext, owner, name)) {
                continue;
            }
            Method m = e.getValue().get(0);
            try {
                m.setAccessible(true);
            } catch (RuntimeException ex) {
                // invoke() will report the problem when the key is called
            }
            put(new ZabbixKeyInfo(name, owner, target, m, faults), ext, target.getClass().getName());
        }
    }

    /**
     * Puts a key unless its name is taken. A built-in Module's key replaces an Extension's key of the same name;
     * any other clash keeps the registered key. Refusals are logged and counted in {@code CONFIG_ERRORS} and the
     * losing Extension's configuration errors.
     *
     * @return true when the key is now registered
     */
    private boolean put(ZabbixKeyInfo info, Extension ext, String what) {
        String name = info.name();
        String owner = info.owner();
        ZabbixKeyInfo prev = keys.putIfAbsent(name, info);
        if (prev == null) {
            return true;
        }
        if (ext == null && !CORE.equals(owner) && prev.extension() != null && keys.replace(name, prev, info)) {
            // Built-in Modules win over Extensions, whatever the creation order.
            log.error("Zabbix key '{}' of {} (extension {}) refused: built-in module {} has it.", name,
                    prev.owner(), prev.extension().id(), owner);
            AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            configError(prev.extension());
            return true;
        }
        log.error("Zabbix key '{}' of {} ({}) is already registered by {}: ignored.", name, owner, what,
                prev.owner());
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
        configError(ext);
        return false;
    }

    private static void configError(Extension ext) {
        if (ext != null) {
            ext.configError();
        }
    }

    private static String signature(Method m) {
        StringBuilder sb = new StringBuilder(m.getName()).append('(');
        for (Class<?> p : m.getParameterTypes()) {
            sb.append(p.getName()).append(',');
        }
        return sb.append(')').toString();
    }

    private static String check(String name, Method m) {
        if (name == null || name.trim().isEmpty()) {
            return "empty key name";
        }
        if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers())) {
            return "not a public instance method";
        }
        if (m.getReturnType() == void.class) {
            return "returns void";
        }
        Class<?>[] pt = m.getParameterTypes();
        for (int i = 0; i < pt.length; i++) {
            boolean last = i == pt.length - 1;
            if (!ZabbixKeyArgs.supported(pt[i], last && m.isVarArgs())) {
                return "unsupported parameter type " + pt[i].getName();
            }
        }
        return null;
    }

    private static void reject(String owner, Object target, Method m, String problem) {
        log.error("Zabbix key of {} ignored: {}.{}: {}", owner, target.getClass().getName(), m.getName(), problem);
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
    }
}
