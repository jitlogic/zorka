/*
 * Copyright 2012-2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.db.jdbc;

import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.HashMap;
import java.util.Map;

/**
 * The names of connection pools: pool key object (held weakly, by identity) to the pool's own name, else
 * {@code <type>-<n>}, {@code n} counted per type from 1 in the order of naming. A generated default that carries a
 * per-JVM hash counts as no name, so that the names, and the Zabbix items made of them, stay over restarts.
 *
 * <p>At most {@code max} live pools are named. A collected one frees its place and the numbering goes on, so an
 * application that keeps creating pools keeps adding wait-time series; {@code metrics.series.max} bounds them.</p>
 */
final class PoolNames {

    static final int MAX = 1000;

    /** Defaults of Tomcat JDBC and UCP: they change with every start. */
    private static final String[] GENERATED = { "Tomcat Connection Pool[", "UniversalConnectionPool(" };

    private final WeakIdentityMap<String> names;
    /** The keys {@link #track} was true for. */
    private final WeakIdentityMap<Boolean> tracked;
    /** Guarded by {@code this}. */
    private final Map<String, Integer> numbers = new HashMap<String, Integer>();

    PoolNames(int max) {
        this.names = new WeakIdentityMap<String>(max);
        this.tracked = new WeakIdentityMap<Boolean>(max);
    }

    /** @return the name of a key; null for a null or unnamed key */
    String get(Object key) {
        return names.get(key);
    }

    /**
     * Names a new key.
     *
     * @param ownName the name the pool has, used when it is a non-blank {@code String} and not a generated default
     * @return true when the key is new and has a name now; false for a named or null key and when the map is full
     */
    boolean add(String type, Object key, Object ownName) {
        if (key == null || names.get(key) != null) {
            return false;
        }
        synchronized (this) {
            if (names.get(key) != null) {
                return false;
            }
            String name = ownName(ownName);
            boolean generate = name == null;
            int n = 0;
            if (generate) {
                Integer last = numbers.get(type);
                n = last != null ? last + 1 : 1;
                name = type + '-' + n;
            }
            names.put(key, name);
            if (names.get(key) == null) {
                return false;
            }
            if (generate) {
                numbers.put(type, n);
            }
            return true;
        }
    }

    /** @return true once per named key: for its first capture, also when a borrow named the key before */
    synchronized boolean track(Object key) {
        return names.get(key) != null && tracked.get(key) == null && tracked.put(key, Boolean.TRUE);
    }

    private static String ownName(Object ownName) {
        if (!(ownName instanceof String)) {
            return null;
        }
        String s = (String) ownName;
        if (s.trim().isEmpty()) {
            return null;
        }
        for (String prefix : GENERATED) {
            if (s.startsWith(prefix)) {
                return null;
            }
        }
        return s;
    }
}
