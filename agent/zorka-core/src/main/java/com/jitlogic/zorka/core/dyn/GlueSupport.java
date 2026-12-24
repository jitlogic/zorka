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

import com.jitlogic.zorka.common.util.ThrowableUtil;

import java.lang.reflect.Method;

/**
 * Static helpers called by generated glue, so that glue bodies stay straight-line code. Public because glue lives
 * in its own loader; not an API.
 */
public final class GlueSupport {

    private GlueSupport() {
    }

    /** An exception thrown by the target of method {@code idx}: one warning, then the glue returns a default. */
    public static void failed(Exception e, GlueContext ctx, int idx) {
        ctx.warnOnce(idx, describe(ctx, idx) + " failed: " + ThrowableUtil.text(e));
    }

    /** A {@link LinkageError} (a signature type that cannot be resolved, for example), as {@link #failed(Exception, GlueContext, int)}. */
    public static void failed(LinkageError e, GlueContext ctx, int idx) {
        ctx.warnOnce(idx, describe(ctx, idx) + " failed: " + ThrowableUtil.text(e));
    }

    private static String describe(GlueContext ctx, int idx) {
        return ctx.iface().getName() + "." + ctx.method(idx).getName() + " on " + ctx.receiver();
    }

    /** Method {@code idx} that could not be bound to a method descriptor of the receiver: a reflective call. */
    public static Object call(GlueContext ctx, int idx, Object receiver, Object[] args) {
        Method m = ctx.method(idx);
        try {
            DynImpl dyn = ctx.dyn();
            return dyn.convert(m.getReturnType(), dyn.invoke(receiver, m.getName(), args, false));
        } catch (RuntimeException | LinkageError e) {
            ctx.warnOnce(idx, describe(ctx, idx) + " failed: " + ThrowableUtil.text(e));
            return null;
        }
    }

    /** The local-interface return value of method {@code idx}: glue again, or the object itself when it implements the interface. */
    public static Object as(Object obj, GlueContext ctx, int idx) {
        return ctx.result(idx).of(obj);
    }

    public static boolean unboxBoolean(Object o) {
        return o != null && (Boolean) o;
    }

    public static byte unboxByte(Object o) {
        return o != null ? (Byte) o : 0;
    }

    public static char unboxChar(Object o) {
        return o != null ? (Character) o : 0;
    }

    public static short unboxShort(Object o) {
        return o != null ? (Short) o : 0;
    }

    public static int unboxInt(Object o) {
        return o != null ? (Integer) o : 0;
    }

    public static long unboxLong(Object o) {
        return o != null ? (Long) o : 0L;
    }

    public static float unboxFloat(Object o) {
        return o != null ? (Float) o : 0f;
    }

    public static double unboxDouble(Object o) {
        return o != null ? (Double) o : 0d;
    }
}
