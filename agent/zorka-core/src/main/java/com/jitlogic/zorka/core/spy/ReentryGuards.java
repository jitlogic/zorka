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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.spy;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Process-wide registry of re-entry guard names. Each name gets a small positive id (ids are never reused), so the
 * submitter keeps per-thread guard depths in a plain int array.
 */
final class ReentryGuards {

    private static final ConcurrentMap<String, Integer> IDS = new ConcurrentHashMap<String, Integer>();
    private static final AtomicInteger LAST = new AtomicInteger();

    private ReentryGuards() {
    }

    /** @return the id of the named guard (1 or more), assigned on first use */
    static int idOf(String name) {
        Integer id = IDS.get(name);
        if (id == null) {
            Integer fresh = LAST.incrementAndGet();
            id = IDS.putIfAbsent(name, fresh);
            if (id == null) {
                id = fresh;
            }
        }
        return id;
    }
}
