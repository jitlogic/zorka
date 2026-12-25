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
package com.jitlogic.zorka.common.util;

import com.jitlogic.zorka.common.stats.ZorkaStats;

import javax.management.openmbean.CompositeData;
import javax.management.openmbean.TabularData;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * A chain of attributes prepared once, for callers that read it on every call: {@link #read(Object)} answers as
 * {@link ObjectInspector#get(ReflectionCache, Object, Object...)} does, with the same warnings, but each step finds its
 * getter or field once per receiver class. A step on a {@link Class} object is the exception: its members depend on the
 * object, so they are looked up by name on each read. Safe for several threads; keeps no receiver class alive.
 */
public final class AttrPath {

    private final Step[] steps;

    private AttrPath(ReflectionCache cache, Object[] keys) {
        steps = new Step[keys.length];
        for (int i = 0; i < keys.length; i++) {
            steps[i] = new Step(cache, keys[i]);
        }
    }

    /**
     * The path of {@link ObjectInspector#get(Object, Object...)}: warnings go to the log.
     *
     * @param keys chain of attribute names (or keys, indexes); empty: the object itself
     */
    public static AttrPath of(Object... keys) {
        return of(ObjectInspector.CACHE, keys);
    }

    /** Same as {@link #of(Object...)}, with member lookups cached in (and warnings sent through) the given cache. */
    public static AttrPath of(ReflectionCache cache, Object... keys) {
        return new AttrPath(cache, keys);
    }

    /**
     * @param obj source object
     * @return the value at the end of the path, or null when a step has none
     */
    public Object read(Object obj) {
        Object cur = obj;
        boolean table = false;
        for (int i = 0; i < steps.length && cur != null; i++) {
            table |= cur instanceof TabularData;
            try {
                cur = steps[i].read(cur);
            } catch (IllegalArgumentException e) {   // as ObjectInspector.get
                if (!table) {
                    throw e;
                }
                return ObjectInspector.missing(cur, steps[i].key, e);
            }
        }
        return cur;
    }

    private static final class Step extends PerClass.Cached<Read> {

        private final ReflectionCache cache;
        private final Object key;

        Step(final ReflectionCache cache, final Object key) {
            super(new PerClass.Table<Read>() {
                @Override
                protected Read find(Class<?> receiver) {
                    return resolve(cache, receiver, key);
                }
            });
            this.cache = cache;
            this.key = key;
        }

        Object read(Object obj) {
            Class<?> c = obj.getClass();
            PerClass<Read> p = cached(c);
            Read r = (p != null ? p : lookup(c)).value;
            if (r.method != null) {
                return ObjectInspector.fetchViaMethod(obj, r.method);
            }
            if (r.field != null) {
                return ObjectInspector.fetchViaField(obj, r.field);
            }
            return r == Read.MISSING ? null : ObjectInspector.getAttr(cache, obj, key);
        }
    }

    /**
     * How a step reads the objects of one class: by a method, by a field, not at all ({@link #MISSING}) or in the
     * {@link #GENERAL} way. It is kept by that class, so it must not refer to the step or the cache.
     */
    private static final class Read {

        /** {@link ObjectInspector#getAttr(ReflectionCache, Object, Object)} on every read. */
        static final Read GENERAL = new Read(null, null);

        /** Null on every read: no such member, or one that cannot be used and has been reported. */
        static final Read MISSING = new Read(null, null);

        final Method method;
        final Field field;

        private Read(Method method, Field field) {
            this.method = method;
            this.field = field;
        }
    }

    /**
     * The member that {@code getAttr} would read, looked up in its order. A receiver that is asked in another way
     * is left to {@code getAttr}.
     */
    private static Read resolve(ReflectionCache cache, Class<?> c, Object key) {
        if (!(key instanceof String) || c == Class.class) {
            return Read.GENERAL;
        }
        String name = (String) key;
        if (name.startsWith("..")) {
            return Read.GENERAL; // getAttr drops both dots
        }
        if (name.endsWith("()")) {
            return byMethod(cache.getter(c, name.substring(0, name.length() - 2)));
        }
        if (name.startsWith(".")) {
            return byField(cache, c, name.substring(1), false);
        }
        if (name.isEmpty() || answersForItself(cache, c, name)) {
            return Read.GENERAL;
        }
        ReflectionCache.Entry e = cache.property(c, name);
        // not MISSING: the property has been reported, its field must not add a second warning
        return e.usable() ? byMethod(e) : byField(cache, c, name, e.reason() != ReflectionCache.Reason.MISSING);
    }

    /** True for the receivers whose attributes {@code getAttr} does not read from their members. */
    private static boolean answersForItself(ReflectionCache cache, Class<?> c, String name) {
        return Throwable.class.isAssignableFrom(c) && ObjectInspector.STACK_TRACE_KEY.equals(name)
                || Map.class.isAssignableFrom(c)
                || List.class.isAssignableFrom(c)
                || c.isArray()
                || CompositeData.class.isAssignableFrom(c)
                || TabularData.class.isAssignableFrom(c)
                || ZorkaStats.class.isAssignableFrom(c)
                || JmxObject.class.isAssignableFrom(c)
                || cache.isJ2eeStats(c);
    }

    private static Read byMethod(ReflectionCache.Entry e) {
        return e.usable() ? new Read(e.method(), null) : Read.MISSING;
    }

    private static Read byField(ReflectionCache cache, Class<?> c, String name, boolean reported) {
        try {
            ReflectionCache.Entry e = reported ? cache.fieldOfReportedProperty(c, name) : cache.field(c, name);
            return e.usable() ? new Read(null, e.field()) : Read.MISSING;
        } catch (RuntimeException e) {
            return Read.MISSING; // as getAttr
        }
    }
}
