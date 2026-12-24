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
package com.jitlogic.zorka.instrument.spring.cloud;

import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.instrument.db.WeakIdentityMap;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Binding names of Spring Cloud Stream by the object a message runs through: the input channel of a consumer binding,
 * the outbound handler of a producer binding. Keys are held weakly and by identity, and there are at most
 * {@value #MAX} of them. Written when a binding is made, read for every message.
 */
final class StreamBindings {

    static final int MAX = 1024;

    private final WeakIdentityMap<String> names = new WeakIdentityMap<String>(MAX);
    private final ModuleLog log;
    private final AtomicBoolean warned = new AtomicBoolean();

    StreamBindings(ModuleLog log) {
        this.log = log;
    }

    /** Ignores a null key, a null or empty name, and a new key when the registry is full. */
    void put(Object key, String name) {
        if (key == null || name == null || name.isEmpty()) {
            return;
        }
        names.put(key, name);
        if (names.get(key) == null && warned.compareAndSet(false, true)) {
            log.warn("More than {} Spring Cloud Stream bindings: the Spans of further ones get no binding name.", MAX);
        }
    }

    /** @return true while nothing is bound; one volatile read */
    boolean isEmpty() {
        return names.size() == 0;
    }

    /** @return the binding name of the object, or null; without bindings this is one volatile read */
    String get(Object key) {
        return isEmpty() ? null : names.get(key);
    }
}
