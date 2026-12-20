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

import com.jitlogic.zorka.common.util.JSONWriter;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The Zabbix keys of one family shared by every {@link StateGaugeSet} declared with the same family and instance label
 * (by different libraries, groups or Modules): one {@code <family>.discovery} over the members' live instances, one
 * {@code <family>.<stat>} per stat, answered by the member that holds the instance (names are unique per instance
 * label, {@link MetricStore#claimName}).
 *
 * <p>Threads: join, leave and key registration run under the store's monitor ({@link MetricStore#joinGaugeFamily},
 * {@link MetricStore#gaugeFamilyStat}, {@link MetricStore#leaveGaugeFamily}). Key functions (Zabbix threads) take no
 * lock: they read the copy-on-write member list, the members' published names and their metric cells; they never call
 * an application getter.</p>
 */
final class StateGaugeFamily {

    final String family;
    final String instanceLabel;
    final ZabbixKeyRegistry keys;
    /** Holder name under which the family is reserved in the store. */
    final String holder;

    private final List<StateGaugeSet> members = new CopyOnWriteArrayList<StateGaugeSet>();
    /** Key arity (1 + const labels) of each stat with a key. */
    private final Map<String, Integer> arities = new ConcurrentHashMap<String, Integer>();
    /** Keys registered (guarded by the store). */
    private final List<ZabbixKeyInfo> registered = new ArrayList<ZabbixKeyInfo>();

    StateGaugeFamily(String family, String instanceLabel, ZabbixKeyRegistry keys) {
        this.family = family;
        this.instanceLabel = instanceLabel;
        this.keys = keys;
        this.holder = "gauge family " + family;
    }

    /** Registers the discovery key (store lock). */
    void start(Extension owner) {
        final String macro = FamilyKeys.macros(new String[] { instanceLabel })[0];
        add(keys.register(owner, holder, family + ".discovery", args -> discovery(macro), -1));
    }

    private void add(ZabbixKeyInfo info) {
        if (info != null) {
            registered.add(info);
        }
    }

    void join(StateGaugeSet set) {
        members.add(set);
    }

    /** @return true when the family has no member left */
    boolean leave(StateGaugeSet set) {
        members.remove(set);
        return members.isEmpty();
    }

    /**
     * Registers the key of a stat on its first declaration (store lock).
     *
     * @return false when the stat already has a key of another arity
     */
    boolean stat(final String stat, int arity, Extension owner) {
        Integer a = arities.get(stat);
        if (a != null) {
            return a == arity;
        }
        arities.put(stat, arity);
        add(keys.register(owner, holder, family + "." + stat, args -> value(stat, args), arity));
        return true;
    }

    /** Removes every key (store lock, last member gone). */
    void removeKeys() {
        for (ZabbixKeyInfo info : registered) {
            keys.remove(info);
        }
        registered.clear();
        arities.clear();
    }

    private Object value(String stat, String[] args) {
        Integer arity = arities.get(stat);
        if (args == null || args.length == 0 || arity == null || args.length != arity) {
            return null;
        }
        for (StateGaugeSet m : members) {
            if (m.instances().contains(args[0])) {
                Object v = m.value(stat, args);
                if (v != null) {
                    return v;
                }
            }
        }
        return null;
    }

    private String discovery(String macro) {
        Set<String> names = new LinkedHashSet<String>();
        for (StateGaugeSet m : members) {
            names.addAll(m.instances());
        }
        List<Map<String, Object>> data = new ArrayList<Map<String, Object>>(names.size());
        for (String name : names) {
            data.add(Collections.<String, Object>singletonMap(macro, name));
        }
        return new JSONWriter().write(Collections.singletonMap("data", data));
    }
}
