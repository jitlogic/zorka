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

import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ModuleFaults;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * A registered Zabbix Key: the name, the owner ({@code core} or a Module id) and the method that answers it.
 */
public final class ZabbixKeyInfo {

    private final String name;
    private final String owner;
    private final Object target;
    private final Method method;
    private final int minArgs;
    private final int maxArgs;
    private final ModuleFaults faults;
    private final Extension extension;

    private static final Method FUNCTION_GET;

    static {
        try {
            FUNCTION_GET = ZabbixKeyFunction.class.getMethod("get", String[].class);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @param faults error accounting of an Extension Module's key, null for core and built-in keys
     */
    ZabbixKeyInfo(String name, String owner, Object target, Method method, ModuleFaults faults) {
        this.name = name;
        this.faults = faults;
        this.extension = faults != null ? faults.extension() : null;
        this.owner = owner;
        this.target = target;
        this.method = method;
        int n = method.getParameterTypes().length;
        if (method.isVarArgs()) {
            this.minArgs = n - 1;
            this.maxArgs = -1;
        } else {
            this.minArgs = n;
            this.maxArgs = n;
        }
    }

    /**
     * A key answered by a function: any number of arguments up to {@code maxArgs}, passed as text.
     *
     * @param extension the Extension owning the key (the dispatcher refuses it while the Extension is tripped), or
     *                  null; a failing function is not counted as the Extension's error
     * @param maxArgs   the most arguments accepted, -1 for any number
     */
    ZabbixKeyInfo(String name, String owner, ZabbixKeyFunction function, Extension extension, int maxArgs) {
        this.name = name;
        this.owner = owner;
        this.target = function;
        this.method = FUNCTION_GET;
        this.faults = null;
        this.extension = extension;
        this.minArgs = 0;
        this.maxArgs = maxArgs < 0 ? -1 : maxArgs;
    }

    public String name() {
        return name;
    }

    /** @return Module id or {@code core} */
    public String owner() {
        return owner;
    }

    /** @return the Extension owning this key, or null for a core or built-in key */
    public Extension extension() {
        return extension;
    }

    public int minArgs() {
        return minArgs;
    }

    /** @return the most arguments accepted, -1 when unbounded */
    public int maxArgs() {
        return maxArgs;
    }

    public boolean accepts(int argc) {
        return argc >= minArgs && (maxArgs < 0 || argc <= maxArgs);
    }

    Method method() {
        return method;
    }

    /**
     * Calls the key method.
     *
     * @param args converted arguments, as {@link ZabbixKeyArgs#convert} returns them
     * @return what the method returned
     * @throws Exception what the method threw (unwrapped); for an Extension key it is counted first
     */
    public Object invoke(Object[] args) throws Exception {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            if (faults != null) {
                faults.error(c, "Zabbix key " + name);
            }
            if (c instanceof Exception) {
                throw (Exception) c;
            }
            if (c instanceof Error) {
                throw (Error) c;
            }
            throw e;
        }
    }

    @Override
    public String toString() {
        return name + " (" + owner + ")";
    }
}
