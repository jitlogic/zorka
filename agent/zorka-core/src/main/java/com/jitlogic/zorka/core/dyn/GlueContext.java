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


package com.jitlogic.zorka.core.dyn;

import com.jitlogic.zorka.api.DynView;

import java.lang.reflect.Method;
import java.util.Set;

/**
 * State shared by all instances of one glue class: where to report, which interface methods it implements and
 * which of them have already warned. Holds names of application classes, never the classes themselves.
 */
public final class GlueContext {

    private final DynImpl dyn;

    private final Class<?> iface;

    private final Method[] methods;

    /** Views of the results of methods that return a local interface; null for the others. */
    private final DynView<?>[] results;

    private final String receiver;

    /** Indexes of the methods that have warned; shared with other builds of the same glue (see {@link DynImpl#warned}). */
    private final Set<Integer> warned;

    GlueContext(DynImpl dyn, Class<?> iface, Method[] methods, DynView<?>[] results, String receiver, Set<Integer> warned) {
        this.dyn = dyn;
        this.iface = iface;
        this.methods = methods;
        this.results = results;
        this.receiver = receiver;
        this.warned = warned;
    }

    DynImpl dyn() {
        return dyn;
    }

    Class<?> iface() {
        return iface;
    }

    Method method(int idx) {
        return methods[idx];
    }

    DynView<?> result(int idx) {
        return results[idx];
    }

    String receiver() {
        return receiver;
    }

    /** Warns about method {@code idx} the first time only. */
    void warnOnce(int idx, String msg) {
        if (warned.add(idx)) {
            dyn.warn(msg);
        }
    }
}
