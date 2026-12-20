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
package com.jitlogic.zorka.instrument.libs;

/**
 * Hand-over between the {@code graphql} Probes of one execution, owned by one Module instance: the key of the
 * execution's Span (the {@code ExecutionInput} given to the outermost {@code executeAsync}), set when it begins and
 * taken by the first {@code executeOperation} on the same thread, or cleared when {@code executeAsync} exits. A nested
 * execution inside a data fetcher sets nothing (the re-entry guard) and finds nothing (already taken).
 */
final class GraphQlStash {

    private final ThreadLocal<Object> execution = new ThreadLocal<Object>();

    void set(Object key) {
        if (key != null) {
            execution.set(key);
        }
    }

    /** @return the key of the thread's execution, once; null when there is none */
    Object take() {
        Object v = execution.get();
        if (v != null) {
            execution.remove();
        }
        return v;
    }

    void clear() {
        execution.remove();
    }
}
