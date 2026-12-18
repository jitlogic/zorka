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
 * of the JVM) and of Modules (dropped when the Module Registry stops). Thread safe: Modules register from
 * transformer threads while requests read.
 */
public class ZabbixKeyRegistry {

    private static final Logger log = LoggerFactory.getLogger(ZabbixKeyRegistry.class);

    public static final String CORE = "core";

    private final ConcurrentHashMap<String, ZabbixKeyInfo> keys = new ConcurrentHashMap<String, ZabbixKeyInfo>();

    /** Registers the keys of a core lib. */
    public void registerCore(Object target) {
        register(CORE, target);
    }

    /** Registers the keys of a Module. */
    public void registerModule(String moduleId, Object module) {
        register(moduleId, module);
    }

    /** Removes every key that is not a core key. */
    public void dropModuleKeys() {
        for (Iterator<ZabbixKeyInfo> it = keys.values().iterator(); it.hasNext(); ) {
            if (!CORE.equals(it.next().owner())) {
                it.remove();
            }
        }
    }

    /** @return the key or null */
    public ZabbixKeyInfo lookup(String name) {
        return keys.get(name);
    }

    /** @return sorted names of all keys */
    public Set<String> names() {
        return new TreeSet<String>(keys.keySet());
    }


    private void register(String owner, Object target) {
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
                        cname(target));
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
                continue;
            }
            Method m = e.getValue().get(0);
            try {
                m.setAccessible(true);
            } catch (RuntimeException ex) {
                // invoke() will report the problem when the key is called
            }
            ZabbixKeyInfo info = new ZabbixKeyInfo(name, owner, target, m);
            ZabbixKeyInfo prev = keys.putIfAbsent(name, info);
            if (prev != null) {
                log.error("Zabbix key '{}' of {} ({}) is already registered by {}: ignored.", name, owner,
                        cname(target), prev.owner());
                AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
            }
        }
    }

    /** Class name for log lines: the slf4j shim of the agent chokes on '$' in arguments. */
    private static String cname(Object o) {
        return o.getClass().getName().replace('$', '.');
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
        log.error("Zabbix key of {} ignored: {}.{}: {}", owner, cname(target), m.getName(), problem);
        AgentDiagnostics.inc(AgentDiagnostics.CONFIG_ERRORS);
    }
}
