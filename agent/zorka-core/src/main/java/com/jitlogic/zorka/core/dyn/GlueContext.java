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

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * State shared by all instances of one glue class: where to report, which interface methods it implements and
 * which of them have already warned. Holds names of application classes, never the classes themselves.
 */
public final class GlueContext {

    private final DynImpl dyn;

    private final Class<?> iface;

    private final Method[] methods;

    private final String receiver;

    private final AtomicIntegerArray warned;

    GlueContext(DynImpl dyn, Class<?> iface, Method[] methods, String receiver) {
        this.dyn = dyn;
        this.iface = iface;
        this.methods = methods;
        this.receiver = receiver;
        this.warned = new AtomicIntegerArray(methods.length);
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

    String receiver() {
        return receiver;
    }

    /** Warns about method {@code idx} the first time only. */
    void warnOnce(int idx, String msg) {
        if (warned.compareAndSet(idx, 0, 1)) {
            dyn.warn(msg);
        }
    }
}
