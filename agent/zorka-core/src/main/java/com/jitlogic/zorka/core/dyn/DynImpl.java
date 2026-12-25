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

import com.jitlogic.zorka.api.Dyn;
import com.jitlogic.zorka.api.DynView;
import com.jitlogic.zorka.common.util.AttrPath;
import com.jitlogic.zorka.common.util.ObjectInspector;
import com.jitlogic.zorka.common.util.PerClass;
import com.jitlogic.zorka.common.util.ReflectionCache;
import com.jitlogic.zorka.common.util.ThrowableUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

/**
 * Reflective implementation of {@link Dyn}: lookups are cached per class in a {@link ReflectionCache}, nothing
 * throws, and every (class, member) problem is reported once through the warning sink.
 *
 * <p>{@link #instance()} is the one used by the agent; its caches are keyed by class and live as long as the
 * classes, so they survive agent reloads.</p>
 */
public final class DynImpl implements Dyn {

    private static final Logger log = LoggerFactory.getLogger(DynImpl.class);

    private static final DynImpl INSTANCE = new DynImpl(new Consumer<String>() {
        @Override
        public void accept(String msg) {
            log.warn(msg);
        }
    });

    /** The Dyn of the agent: one per JVM, warnings go to the log. */
    public static DynImpl instance() {
        return INSTANCE;
    }

    private static final ClassLoader PLATFORM = ClassLoader.getSystemClassLoader().getParent();

    private final Consumer<String> sink;

    private final ReflectionCache cache;

    /** Interface check per interface: "" when it passes, else the message of the IllegalArgumentException. */
    private final ClassValue<String> interfaceChecks = new ClassValue<String>() {
        @Override
        protected String computeValue(Class<?> iface) {
            String msg = checkInterface(iface, new HashSet<Class<?>>());
            return msg != null ? msg : "";
        }
    };

    /** Builds the glue factory of one (interface, receiver class); a seam of the fallback to the Proxy. */
    interface GlueMaker {
        GlueFactory build(DynImpl dyn, Class<?> iface, Class<?> receiver) throws Exception;
    }

    /** Null: no glue, the Proxy only. */
    private final GlueMaker glueMaker;

    /** Glue factories per interface and receiver class, shared by {@link #as} and the handles of {@link #view}. */
    private final ConcurrentMap<Class<?>, GlueFactories> glues = new ConcurrentHashMap<Class<?>, GlueFactories>();

    /**
     * @param warnings receives each warning (see {@link Dyn})
     */
    public DynImpl(Consumer<String> warnings) {
        this(warnings, true);
    }

    /**
     * @param warnings receives each warning (see {@link Dyn})
     * @param glue     false: {@link #as} always answers with the reflective Proxy, never with generated glue
     */
    public DynImpl(Consumer<String> warnings, boolean glue) {
        this(warnings, glue ? GlueBuilder::build : null);
    }

    /** @param glueMaker builds the glue factories; null: {@link #as} always answers with the Proxy */
    DynImpl(Consumer<String> warnings, GlueMaker glueMaker) {
        this.sink = warnings;
        this.cache = new ReflectionCache(warnings);
        this.glueMaker = glueMaker;
    }

    /** The warning sink; glue classes report through it too. */
    void warn(String msg) {
        sink.accept(msg);
    }

    // ---- call -------------------------------------------------------------------------------------------------

    @Override
    public Object call(Object obj, String name, Object... args) {
        return invoke(obj, name, args, true, false);
    }

    @Override
    public Object callOrThrow(Object obj, String name, Object... args) {
        return invoke(obj, name, args, true, true);
    }

    /** {@link #call}; {@code warnMisses} false keeps silent about a missing method (glue has warned already). */
    Object invoke(Object obj, String name, Object[] args, boolean warnMisses) {
        return invoke(obj, name, args, warnMisses, false);
    }

    /** {@code rethrow}: an exception of the target method goes to the caller (see {@link #callOrThrow}). */
    private Object invoke(Object obj, String name, Object[] args, boolean warnMisses, boolean rethrow) {
        if (obj == null || name == null) {
            return null;
        }
        Object[] a = args != null ? args : NO_ARGS;
        ReflectionCache.Entry e = null;
        try {
            Class<?> clazz = obj.getClass();
            e = cache.methods(clazz, name, a.length);
            if (!e.usable()) {
                if (warnMisses && e.reason() == ReflectionCache.Reason.MISSING) {
                    cache.warnOnce(e, "No method " + name + "/" + a.length + " in " + clazz.getName());
                }
                return null;
            }
            if (a.length == 0) { // every candidate accepts no arguments: the most preferred one
                return e.method().invoke(obj, a);
            }
            for (Method m : e.methods()) {
                if (accepts(m.getParameterTypes(), a)) {
                    return m.invoke(obj, a);
                }
            }
            cache.warnOnce(e, "No method " + name + " in " + clazz.getName() + " accepts arguments " + describe(a));
        } catch (InvocationTargetException ex) {
            if (rethrow) {
                throw unchecked(ex.getCause());
            }
            warnOnce(e, "Method " + name + " of " + obj.getClass().getName() + " threw " + ThrowableUtil.text(ex.getCause()));
        } catch (Exception | LinkageError ex) {
            warnOnce(e, "Cannot call " + name + " of " + obj.getClass().getName() + ": " + ex);
        }
        return null;
    }

    private static final Object[] NO_ARGS = new Object[0];

    private static RuntimeException unchecked(Throwable t) {
        if (t instanceof RuntimeException) {
            return (RuntimeException) t;
        }
        if (t instanceof Error) {
            throw (Error) t;
        }
        return new UndeclaredThrowableException(t);
    }

    private void warnOnce(ReflectionCache.Entry e, String msg) {
        if (e != null) {
            cache.warnOnce(e, msg);
        } else {
            warn(msg);
        }
    }

    private static String describe(Object[] args) {
        StringBuilder sb = new StringBuilder("(");
        for (int i = 0; i < args.length; i++) {
            sb.append(i > 0 ? ", " : "").append(args[i] != null ? args[i].getClass().getName() : "null");
        }
        return sb.append(')').toString();
    }

    /** Null fits any reference type, a wrapper fits its primitive; no widening. */
    private static boolean accepts(Class<?>[] types, Object[] args) {
        for (int i = 0; i < types.length; i++) {
            Class<?> t = types[i];
            Object a = args[i];
            if (a == null) {
                if (t.isPrimitive()) {
                    return false;
                }
            } else if (t.isPrimitive()) {
                if (wrapperOf(t) != a.getClass()) {
                    return false;
                }
            } else if (!t.isInstance(a)) {
                return false;
            }
        }
        return true;
    }

    private static Class<?> wrapperOf(Class<?> p) {
        if (p == int.class) return Integer.class;
        if (p == long.class) return Long.class;
        if (p == boolean.class) return Boolean.class;
        if (p == double.class) return Double.class;
        if (p == float.class) return Float.class;
        if (p == short.class) return Short.class;
        if (p == byte.class) return Byte.class;
        if (p == char.class) return Character.class;
        return Void.class;
    }

    // ---- field, get, each -------------------------------------------------------------------------------------

    @Override
    public Object field(Object obj, String name) {
        if (obj == null || name == null) {
            return null;
        }
        ReflectionCache.Entry e = null;
        try {
            e = cache.instanceField(obj.getClass(), name);
            return read(e, obj, name);
        } catch (Exception | LinkageError ex) {
            return unreadable(e, obj, name, ex);
        }
    }

    /** The value of the field looked up as {@code e}; a missing one gives null with one warning. */
    private Object read(ReflectionCache.Entry e, Object obj, String name) throws IllegalAccessException {
        if (e.usable()) {
            return e.field().get(obj);
        }
        if (e.reason() == ReflectionCache.Reason.MISSING) {
            cache.warnOnce(e, "No field " + name + " in " + obj.getClass().getName());
        }
        return null;
    }

    private Object unreadable(ReflectionCache.Entry e, Object obj, String name, Throwable ex) {
        warnOnce(e, "Cannot read field " + name + " of " + obj.getClass().getName() + ": " + ex);
        return null;
    }

    @Override
    public DynView<Object> fieldView(String name) {
        return new FieldView(name);
    }

    /** Handle of {@link #field}. */
    private final class FieldView extends PerClass.Cached<ReflectionCache.Entry> implements DynView<Object> {

        private final String name;

        FieldView(final String name) {
            super(new PerClass.Table<ReflectionCache.Entry>() {
                @Override
                protected ReflectionCache.Entry find(Class<?> receiver) {
                    return cache.instanceField(receiver, name);
                }
            });
            this.name = name;
        }

        @Override
        public Object of(Object obj) {
            if (obj == null || name == null) {
                return null;
            }
            ReflectionCache.Entry e = null;
            try {
                Class<?> c = obj.getClass();
                PerClass<ReflectionCache.Entry> p = cached(c);
                e = (p != null ? p : lookup(c)).value;
                return read(e, obj, name);
            } catch (Exception | LinkageError ex) {
                return unreadable(e, obj, name, ex);
            }
        }
    }

    @Override
    public Object get(Object obj, String... path) {
        if (obj == null || path == null) {
            return obj;
        }
        try {
            return ObjectInspector.get(cache, obj, (Object[]) path);
        } catch (Exception | LinkageError ex) {
            return null; // like a miss of ${...}: silent
        }
    }

    @Override
    public DynView<Object> pathView(String... path) {
        if (path == null) {
            return obj -> obj; // as get
        }
        final AttrPath attrs = AttrPath.of(cache, (Object[]) path);
        return obj -> {
            try {
                return attrs.read(obj);
            } catch (Exception | LinkageError ex) {
                return null; // as get
            }
        };
    }

    @Override
    public Iterable<Object> each(Object obj) {
        try {
            return elements(obj);
        } catch (Exception | LinkageError ex) {
            return Collections.emptyList();
        }
    }

    @SuppressWarnings("unchecked")
    private static Iterable<Object> elements(Object obj) {
        if (obj == null) {
            return Collections.emptyList();
        } else if (obj instanceof Iterable) {
            return (Iterable<Object>) obj;
        } else if (obj instanceof Iterator) {
            List<Object> list = new ArrayList<Object>();
            for (Iterator<Object> i = (Iterator<Object>) obj; i.hasNext(); ) {
                list.add(i.next());
            }
            return list;
        } else if (obj instanceof Enumeration) {
            return Collections.list((Enumeration<Object>) obj);
        } else if (obj instanceof Object[]) {
            return Arrays.asList((Object[]) obj);
        } else if (obj.getClass().isArray()) {
            int n = Array.getLength(obj);
            List<Object> list = new ArrayList<Object>(n);
            for (int i = 0; i < n; i++) {
                list.add(Array.get(obj, i));
            }
            return list;
        } else if (obj instanceof Map) {
            return (Iterable<Object>) (Iterable<?>) ((Map<?, ?>) obj).entrySet();
        }
        return Collections.singletonList(obj);
    }

    // ---- as ---------------------------------------------------------------------------------------------------

    @Override
    @SuppressWarnings("unchecked")
    public <T> T as(Class<T> iface, Object obj) {
        if (obj == null) {
            return null;
        }
        if (iface.isInstance(obj)) {
            return (T) obj;
        }
        check(iface);
        return (T) glues(iface).get(obj.getClass()).value.wrap(obj);
    }

    private void check(Class<?> iface) {
        String msg = interfaceChecks.get(iface);
        if (!msg.isEmpty()) {
            throw new IllegalArgumentException(msg);
        }
    }

    @Override
    public <T> DynView<T> view(Class<T> iface) {
        check(iface);
        return new View<T>(iface);
    }

    /** Handle of {@link #as}. */
    private final class View<T> extends PerClass.Cached<GlueFactory> implements DynView<T> {

        private final Class<T> iface;

        View(Class<T> iface) {
            super(glues(iface));
            this.iface = iface;
        }

        @Override
        @SuppressWarnings("unchecked")
        public T of(Object obj) {
            if (obj == null) {
                return null;
            }
            Class<?> c = obj.getClass();
            PerClass<GlueFactory> p = cached(c); // never a class that implements iface: those do not get to lookup
            if (p == null) {
                if (iface.isInstance(obj)) {
                    return (T) obj;
                }
                p = lookup(c);
            }
            return (T) p.value.wrap(obj);
        }
    }

    /**
     * The interface methods (by index) that have warned for one receiver class. Threads that meet a class at the same
     * time may each build its glue; one is kept, but all of them report here.
     */
    Set<Integer> warned(Class<?> iface, Class<?> receiver) {
        return glues(iface).warned.get(receiver);
    }

    private GlueFactories glues(Class<?> iface) {
        GlueFactories factories = glues.get(iface);
        if (factories == null) {
            glues.putIfAbsent(iface, new GlueFactories(iface));
            factories = glues.get(iface);
        }
        return factories;
    }

    /**
     * Makes the objects of {@code iface}, which has passed the check, that forward to one receiver class: generated
     * glue, or the {@link Proxy} when glue is off or cannot be built.
     */
    private final class GlueFactories extends PerClass.Table<GlueFactory> {

        /** In {@link #warned}: the glue itself could not be built. */
        private static final int BUILD = -1;

        private final Class<?> iface;

        private final ClassValue<Set<Integer>> warned = new ClassValue<Set<Integer>>() {
            @Override
            protected Set<Integer> computeValue(Class<?> receiver) {
                return ConcurrentHashMap.newKeySet(4);
            }
        };

        GlueFactories(Class<?> iface) {
            this.iface = iface;
        }

        @Override
        protected GlueFactory find(Class<?> receiver) {
            if (glueMaker != null) {
                try {
                    return glueMaker.build(DynImpl.this, iface, receiver);
                } catch (Exception | LinkageError e) {
                    if (warned.get(receiver).add(BUILD)) {
                        warn("Cannot generate glue of " + iface.getName() + " for " + receiver.getName() + ", using a proxy: " + e);
                    }
                }
            }
            return new GlueFactory() {
                @Override
                public Object wrap(Object o) {
                    return proxy(iface, o);
                }
            };
        }
    }

    Object proxy(Class<?> iface, Object obj) {
        return Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[]{iface}, new Forwarder(obj));
    }

    private final class Forwarder implements InvocationHandler {

        private final Object target;

        Forwarder(Object target) {
            this.target = target;
        }

        @Override
        public Object invoke(Object proxy, Method m, Object[] args) {
            if (m.getDeclaringClass() == Object.class) {
                switch (m.getName()) {
                    case "equals":
                        return target.equals(args[0]);
                    case "hashCode":
                        return target.hashCode();
                    default:
                        return target.toString();
                }
            }
            Class<?> rt = m.getReturnType();
            try {
                return convert(rt, call(target, m.getName(), args));
            } catch (RuntimeException | LinkageError e) {
                warn("Cannot convert result of " + m.getName() + " to " + rt.getName() + ": " + e);
                return rt.isPrimitive() && rt != void.class ? defaultOf(rt) : null;
            }
        }
    }

    Object convert(Class<?> rt, Object r) {
        if (rt == void.class) {
            return null;
        }
        if (rt.isPrimitive()) {
            return r != null && wrapperOf(rt) == r.getClass() ? r : defaultOf(rt);
        }
        if (r == null || rt.isInstance(r)) {
            return r;
        }
        return isJdk(rt) ? null : as(rt, r);
    }

    private static Object defaultOf(Class<?> p) {
        if (p == boolean.class) return Boolean.FALSE;
        if (p == int.class) return 0;
        if (p == long.class) return 0L;
        if (p == double.class) return 0.0;
        if (p == float.class) return 0.0f;
        if (p == short.class) return (short) 0;
        if (p == byte.class) return (byte) 0;
        return (char) 0;
    }

    // ---- interface check --------------------------------------------------------------------------------------

    /** {@code java.*} and {@code javax.*} types of the bootstrap or platform loader (and primitives). */
    static boolean isJdk(Class<?> c) {
        while (c.isArray()) {
            c = c.getComponentType();
        }
        if (c.isPrimitive()) {
            return true;
        }
        String n = c.getName();
        if (n.startsWith("java.") || n.startsWith("javax.")) {
            ClassLoader l = c.getClassLoader();
            return l == null || l == PLATFORM;
        }
        return false;
    }

    /** Null when {@code iface} can be presented to application objects, else why not. */
    private static String checkInterface(Class<?> iface, Set<Class<?>> visited) {
        if (!iface.isInterface()) {
            return iface.getName() + " is not an interface";
        }
        if (!Modifier.isPublic(iface.getModifiers())) {
            return iface.getName() + " is not public";
        }
        if (!visited.add(iface)) {
            return null;
        }
        try {
            for (Method m : iface.getMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.isDefault()) {
                    continue;
                }
                for (Class<?> p : m.getParameterTypes()) {
                    if (!isJdk(p)) {
                        return iface.getName() + "." + m.getName() + ": parameter type " + p.getName()
                                + " is not a primitive or JDK type";
                    }
                }
                Class<?> r = m.getReturnType();
                if (r != void.class && !isJdk(r)) {
                    if (!r.isInterface()) {
                        return iface.getName() + "." + m.getName() + ": return type " + r.getName()
                                + " is not a primitive, JDK type or interface";
                    }
                    String nested = checkInterface(r, visited);
                    if (nested != null) {
                        return iface.getName() + "." + m.getName() + ": " + nested;
                    }
                }
            }
        } catch (LinkageError e) {
            return iface.getName() + ": cannot read signatures: " + e;
        }
        return null;
    }
}
