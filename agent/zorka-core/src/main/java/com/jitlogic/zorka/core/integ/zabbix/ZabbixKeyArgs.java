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

import java.util.List;
import java.util.regex.Pattern;

/**
 * Conversion of the text arguments of a {@link ZabbixKeyQuery} to the parameter types of a key method.
 */
public final class ZabbixKeyArgs {

    private static final Pattern INTEGER = Pattern.compile("-?[0-9]+");
    private static final Pattern DECIMAL = Pattern.compile("-?[0-9]+\\.[0-9]+");

    private ZabbixKeyArgs() {
    }

    /**
     * @param type        parameter type
     * @param varargsTail true for the last parameter of a varargs method
     * @return true if a key method may declare such a parameter
     */
    static boolean supported(Class<?> type, boolean varargsTail) {
        if (varargsTail) {
            return type == String[].class || type == Object[].class;
        }
        return type == String.class || type == Object.class
                || type == int.class || type == Integer.class
                || type == long.class || type == Long.class
                || type == double.class || type == Double.class
                || type == boolean.class || type == Boolean.class;
    }

    /**
     * Converts arguments for {@link ZabbixKeyInfo#invoke}. Variable arguments are packed into the trailing array.
     *
     * @throws ZabbixKeyException {@code wrong number of arguments} or {@code invalid argument N: <type> expected}
     */
    public static Object[] convert(ZabbixKeyInfo info, List<ZabbixKeyQuery.Arg> args) {
        if (!info.accepts(args.size())) {
            throw new ZabbixKeyException("wrong number of arguments");
        }

        Class<?>[] types = info.method().getParameterTypes();
        boolean varargs = info.method().isVarArgs();
        int fixed = varargs ? types.length - 1 : types.length;
        Object[] rslt = new Object[types.length];

        for (int i = 0; i < fixed; i++) {
            rslt[i] = convert(args.get(i), types[i], i + 1);
        }

        if (varargs) {
            Class<?> ct = types[fixed].getComponentType();
            Object[] rest = (Object[]) java.lang.reflect.Array.newInstance(ct, args.size() - fixed);
            for (int i = fixed; i < args.size(); i++) {
                rest[i - fixed] = convert(args.get(i), ct, i + 1);
            }
            rslt[fixed] = rest;
        }

        return rslt;
    }

    private static Object convert(ZabbixKeyQuery.Arg arg, Class<?> type, int pos) {
        String s = arg.text();
        try {
            if (type == String.class) {
                return s;
            } else if (type == Object.class) {
                return toObject(arg);
            } else if (type == int.class || type == Integer.class) {
                return Integer.parseInt(s);
            } else if (type == long.class || type == Long.class) {
                return Long.parseLong(s);
            } else if (type == double.class || type == Double.class) {
                return Double.parseDouble(s);
            } else if (type == boolean.class || type == Boolean.class) {
                if ("true".equalsIgnoreCase(s) || "yes".equalsIgnoreCase(s) || "1".equals(s)) {
                    return Boolean.TRUE;
                } else if ("false".equalsIgnoreCase(s) || "no".equalsIgnoreCase(s) || "0".equals(s)) {
                    return Boolean.FALSE;
                }
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new ZabbixKeyException("invalid argument " + pos + ": " + type.getSimpleName() + " expected");
    }

    private static Object toObject(ZabbixKeyQuery.Arg arg) {
        String s = arg.text();
        if (!arg.quoted()) {
            if (INTEGER.matcher(s).matches()) {
                try {
                    long l = Long.parseLong(s);
                    return l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE ? (Object) Integer.valueOf((int) l) : (Object) Long.valueOf(l);
                } catch (NumberFormatException e) {
                    return s; // beyond long range
                }
            } else if (DECIMAL.matcher(s).matches()) {
                return Double.valueOf(s);
            }
        }
        return s;
    }
}
