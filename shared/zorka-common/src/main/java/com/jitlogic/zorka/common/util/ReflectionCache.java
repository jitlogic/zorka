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

package com.jitlogic.zorka.common.util;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Cached lookups of methods and fields of application classes, misses included.
 *
 * <p>Results are kept per class in a {@link ClassValue}, so they go away with the class. A member is made
 * accessible at most once, when its entry is created, and never reset. A member that cannot be made accessible
 * (JDK 16+ strong encapsulation) and a {@link LinkageError} during lookup are cached as such and reported once
 * through the warning sink; plain misses are silent, callers decide whether to warn about them
 * ({@link #warnOnce}).</p>
 *
 * <p>Two families of lookups share the cache: {@link #getter} and {@link #field} follow
 * {@link ObjectInspector} (public methods without arguments, static ones included; fields up the superclass chain),
 * {@link #methods} and {@link #instanceField} follow {@code Dyn} (instance methods by name and arity, possibly
 * several candidates). Entries hold no reference to the cache, its {@link ClassValue} or the sink.</p>
 *
 * <p>Not final only for tests that count its lookups.</p>
 */
public class ReflectionCache {

    /** Why an entry has no usable member. */
    public enum Reason {
        /** No such member. */
        MISSING,
        /** The member exists but cannot be made accessible. */
        INACCESSIBLE,
        /** Looking the member up failed with a {@link LinkageError} (a signature type could not be resolved). */
        LINKAGE
    }

    /** Result of one lookup. Immutable apart from its warned flag. */
    public static final class Entry {

        private static final Method[] NO_METHODS = new Method[0];

        private final Method[] methods;
        private final Field field;
        private final Reason reason;
        private final String detail;
        private final AtomicBoolean warned = new AtomicBoolean();

        private Entry(Method[] methods, Field field, Reason reason, String detail) {
            this.methods = methods;
            this.field = field;
            this.reason = reason;
            this.detail = detail;
        }

        /** The member (first candidate), or null on a miss. An {@link Reason#INACCESSIBLE} getter or field entry keeps its member. */
        public Method method() {
            return methods.length > 0 ? methods[0] : null;
        }

        /** Candidates in order of preference; empty on a miss. Must not be modified. */
        public Method[] methods() {
            return methods;
        }

        /** The field, or null on a miss. */
        public Field field() {
            return field;
        }

        /** Null when the member can be used, else why it cannot. */
        public Reason reason() {
            return reason;
        }

        /** True when a member was found and is accessible. */
        public boolean usable() {
            return reason == null;
        }

        /** Description of the failure, null when {@link #usable()}. */
        public String detail() {
            return detail;
        }
    }

    /**
     * The entries of one class: a map per kind of lookup, keyed by the name as the caller passed it, so that a hit
     * builds no String (and the hash of a name is computed once).
     */
    private static final class Members {
        private final ConcurrentHashMap<String, Entry> getters = new ConcurrentHashMap<String, Entry>();
        private final ConcurrentHashMap<String, Entry> properties = new ConcurrentHashMap<String, Entry>();
        private final ConcurrentHashMap<String, Entry> classProperties = new ConcurrentHashMap<String, Entry>();
        /** Whether the class is a J2EE {@code Stats}; null until asked. A benign race: every thread finds the same. */
        private volatile Boolean j2eeStats;
        private final ConcurrentHashMap<String, Entry> fields = new ConcurrentHashMap<String, Entry>();
        /** Entries of {@link #fields} under "." keys; apart, as a miss of a field name may be cached under such a key. */
        private final ConcurrentHashMap<String, Entry> fieldKeys = new ConcurrentHashMap<String, Entry>();
        private final ConcurrentHashMap<String, Entry> instanceFields = new ConcurrentHashMap<String, Entry>();
        private final ConcurrentHashMap<String, ByArity> methods = new ConcurrentHashMap<String, ByArity>();
    }

    /** The {@link #methods} entries of one name: an immutable chain with one node per arity looked up. */
    private static final class ByArity {
        private final int arity;
        private final Entry entry;
        private final ByArity next;

        private ByArity(int arity, Entry entry, ByArity next) {
            this.arity = arity;
            this.entry = entry;
            this.next = next;
        }

        /** The entry of {@code arity} in the chain starting at {@code node}, or null. */
        private static Entry find(ByArity node, int arity) {
            for (ByArity n = node; n != null; n = n.next) {
                if (n.arity == arity) {
                    return n.entry;
                }
            }
            return null;
        }
    }

    private final Consumer<String> sink;

    private final ClassValue<Members> members = new ClassValue<Members>() {
        @Override
        protected Members computeValue(Class<?> type) {
            return new Members();
        }
    };

    /**
     * @param warnings receives one message per entry that cannot be used (and per {@link #warnOnce})
     */
    public ReflectionCache(Consumer<String> warnings) {
        this.sink = warnings;
    }

    /**
     * Sends {@code msg} to the warning sink unless this entry has already warned (for any cause).
     *
     * @return true if the message was sent
     */
    public boolean warnOnce(Entry entry, String msg) {
        if (entry.warned.compareAndSet(false, true)) {
            try {
                sink.accept(msg);
            } catch (RuntimeException e) {
                // a broken sink must not break the caller
            }
            return true;
        }
        return false;
    }

    // ---- ObjectInspector family -------------------------------------------------------------------------------

    /**
     * Public method {@code name} without arguments, found as {@link Class#getMethod} does (static ones included).
     * A method declared by a non-public class is replaced by the same method of a public supertype when there is
     * one, otherwise made accessible.
     */
    public Entry getter(Class<?> clazz, String name) {
        ConcurrentHashMap<String, Entry> known = members.get(clazz).getters;
        Entry e = known.get(name);
        return e != null ? e : publish(known, name, findGetter(clazz, name));
    }

    /**
     * The getter of property {@code name}: the first usable of {@code getName}, {@code isName} and {@code name}, each
     * found as by {@link #getter}. When none is usable the reason is {@link Reason#INACCESSIBLE} if a getter cannot
     * be accessed, else {@link Reason#LINKAGE} if a getter could not be looked up, else {@link Reason#MISSING}.
     * The property is reported at most once: of its inaccessible getters only the first is reported and cached.
     */
    public Entry property(Class<?> clazz, String name) {
        ConcurrentHashMap<String, Entry> known = members.get(clazz).properties;
        Entry e = known.get(name);
        return e != null ? e : publish(known, name, findProperty(name, clazz));
    }

    /**
     * {@link #property} for the class {@code c} as the receiver: each of the three names is looked up on
     * {@link Class} and then on {@code c} itself.
     */
    Entry classProperty(Class<?> c, String name) {
        ConcurrentHashMap<String, Entry> known = members.get(c).classProperties;
        Entry e = known.get(name);
        return e != null ? e : publish(known, name, findProperty(name, Class.class, c));
    }

    /** True when the class implements {@code javax.management.j2ee.statistics.Stats}. */
    boolean isJ2eeStats(Class<?> clazz) {
        Members m = members.get(clazz);
        Boolean known = m.j2eeStats;
        if (known == null) {
            known = ZorkaUtil.instanceOf(clazz, "javax.management.j2ee.statistics.Stats");
            m.j2eeStats = known;
        }
        return known;
    }

    /** Field {@code name} declared by {@code clazz} or its superclasses (static ones included). */
    public Entry field(Class<?> clazz, String name) {
        ConcurrentHashMap<String, Entry> known = members.get(clazz).fields;
        Entry e = known.get(name);
        return e != null ? e : publish(known, name, findField(clazz, name, false));
    }

    /**
     * {@link #field} by the key of an {@link ObjectInspector} attribute starting with "." (one or two dots, then the
     * field name): the same entry, so a failure is reported once for the key and the name together.
     */
    Entry fieldByKey(Class<?> clazz, String key) {
        ConcurrentHashMap<String, Entry> known = members.get(clazz).fieldKeys;
        Entry e = known.get(key);
        if (e == null) {
            e = field(clazz, key.substring(key.startsWith("..") ? 2 : 1));
            known.putIfAbsent(key, e);
        }
        return e;
    }

    /**
     * {@link #field} for the field step of a property read whose getter lookup has been reported already: a failure
     * of the field lookup is cached without a warning of its own.
     */
    Entry fieldOfReportedProperty(Class<?> clazz, String name) {
        ConcurrentHashMap<String, Entry> known = members.get(clazz).fields;
        Entry e = known.get(name);
        if (e != null) {
            return e;
        }
        Entry found = findField(clazz, name, false);
        if (found.reason == Reason.LINKAGE || found.reason == Reason.INACCESSIBLE) {
            found.warned.set(true);
        }
        return publish(known, name, found);
    }

    // ---- Dyn family -------------------------------------------------------------------------------------------

    /**
     * Instance methods {@code name} with {@code arity} parameters, in order of preference: public methods of
     * public supertypes (the class and its superclasses, then interfaces breadth-first), then other declared
     * methods up the class chain, made accessible once. A signature appears once.
     */
    public Entry methods(Class<?> clazz, String name, int arity) {
        ConcurrentHashMap<String, ByArity> known = members.get(clazz).methods;
        Entry e = ByArity.find(known.get(name), arity);
        return e != null ? e : publish(known, name, arity, findMethods(clazz, name, arity));
    }

    /** Instance field {@code name} declared by {@code clazz} or its superclasses. */
    public Entry instanceField(Class<?> clazz, String name) {
        ConcurrentHashMap<String, Entry> known = members.get(clazz).instanceFields;
        Entry e = known.get(name);
        return e != null ? e : publish(known, name, findField(clazz, name, true));
    }

    // ---- implementation ---------------------------------------------------------------------------------------

    /** Publishes an entry created outside of any lock; a lost race returns the winner's entry, without a warning. */
    private Entry publish(ConcurrentHashMap<String, Entry> known, String name, Entry created) {
        Entry prev = known.putIfAbsent(name, created);
        return prev != null ? prev : published(created);
    }

    /** {@link #publish} into the chain of a method name; retries when another arity was added meanwhile. */
    private Entry publish(ConcurrentHashMap<String, ByArity> known, String name, int arity, Entry created) {
        while (true) {
            ByArity head = known.get(name);
            Entry prev = ByArity.find(head, arity);
            if (prev != null) {
                return prev;
            }
            ByArity node = new ByArity(arity, created, head);
            if (head == null ? known.putIfAbsent(name, node) == null : known.replace(name, head, node)) {
                return published(created);
            }
        }
    }

    private Entry published(Entry created) {
        if (created.reason == Reason.INACCESSIBLE || created.reason == Reason.LINKAGE) {
            warnOnce(created, created.detail);
        }
        return created;
    }

    private static final ClassLoader PLATFORM = ClassLoader.getSystemClassLoader().getParent();

    /** Class of the JDK that is not an exported API ({@code sun.*}, {@code com.sun.*}, {@code jdk.*}). */
    private static boolean jdkInternal(Class<?> c) {
        String n = c.getName();
        if (n.startsWith("sun.") || n.startsWith("com.sun.") || n.startsWith("jdk.")) {
            ClassLoader l = c.getClassLoader();
            return l == null || l == PLATFORM;
        }
        return false;
    }

    /** Members of such a class that are public can be used without changing accessibility. */
    private static boolean openType(Class<?> c) {
        return Modifier.isPublic(c.getModifiers()) && !jdkInternal(c);
    }

    private static boolean open(Method m) {
        return Modifier.isPublic(m.getModifiers()) && openType(m.getDeclaringClass());
    }

    private static String makeAccessible(AccessibleObject o) {
        try {
            o.setAccessible(true);
            return null;
        } catch (RuntimeException e) { // InaccessibleObjectException (JDK 9+) or SecurityException
            return e.toString();
        }
    }

    private static String describe(Class<?> c, String what) {
        return what + " of " + c.getName();
    }

    private static Entry miss() {
        return new Entry(Entry.NO_METHODS, null, Reason.MISSING, null);
    }

    private static Entry linkage(Class<?> c, String what, LinkageError e) {
        return new Entry(Entry.NO_METHODS, null, Reason.LINKAGE,
                "Cannot look up " + describe(c, what) + ": " + e);
    }

    private static Entry inaccessible(Class<?> c, String what, String why) {
        return new Entry(Entry.NO_METHODS, null, Reason.INACCESSIBLE,
                "Cannot access " + describe(c, what) + ": " + why);
    }

    /** The class, its superclasses, then all interfaces breadth-first. */
    private static List<Class<?>> supertypes(Class<?> c) {
        List<Class<?>> out = new ArrayList<Class<?>>();
        Set<Class<?>> seen = new HashSet<Class<?>>();
        ArrayDeque<Class<?>> ifaces = new ArrayDeque<Class<?>>();
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            if (seen.add(k)) {
                out.add(k);
            }
            ifaces.addAll(Arrays.asList(k.getInterfaces()));
        }
        while (!ifaces.isEmpty()) {
            Class<?> i = ifaces.poll();
            if (seen.add(i)) {
                out.add(i);
                ifaces.addAll(Arrays.asList(i.getInterfaces()));
            }
        }
        return out;
    }

    /** The first usable getter of the property: each name in turn, on each of {@code owners} in turn. */
    private Entry findProperty(String name, Class<?>... owners) {
        String cap = name.substring(0, 1).toUpperCase() + name.substring(1);
        Entry unread = null;
        Entry inaccessible = null;
        for (String getter : new String[]{"get" + cap, "is" + cap, name}) {
            for (Class<?> owner : owners) {
                ConcurrentHashMap<String, Entry> known = members.get(owner).getters;
                Entry e = known.get(getter);
                if (e == null) {
                    e = findGetter(owner, getter);
                    // publishing reports a failure: one warning for the property, not one per name
                    if (e.reason != Reason.LINKAGE && (e.reason != Reason.INACCESSIBLE || inaccessible == null)) {
                        e = publish(known, getter, e);
                    }
                }
                if (e.usable()) {
                    return e;
                }
                if (e.reason == Reason.LINKAGE && unread == null) {
                    unread = e;
                }
                if (e.reason == Reason.INACCESSIBLE && inaccessible == null) {
                    inaccessible = e;
                }
            }
        }
        if (inaccessible != null) {
            return inaccessible;
        }
        return unread != null ? unread : miss();
    }

    /**
     * A class whose methods cannot be listed (see {@link #findMethods}) is left out, the receiver's class included;
     * the lookup fails only when no other class or interface has the method.
     */
    private Entry findGetter(Class<?> clazz, String name) {
        Method m;
        try {
            m = publicMethod(clazz, name);
        } catch (LinkageError e) {
            return linkage(clazz, "method " + name + "()", e);
        }
        if (m == null) {
            return miss();
        }
        if (!open(m) && !Modifier.isStatic(m.getModifiers())) {
            try {
                for (Class<?> t : supertypes(clazz)) {
                    if (t == m.getDeclaringClass() || !openType(t)) {
                        continue;
                    }
                    try {
                        Method alt = t.getDeclaredMethod(name);
                        if (open(alt) && !Modifier.isStatic(alt.getModifiers())) {
                            return new Entry(new Method[]{alt}, null, null, null);
                        }
                    } catch (NoSuchMethodException | LinkageError e) {
                        // try the next supertype
                    }
                }
            } catch (LinkageError e) {
                return linkage(clazz, "method " + name + "()", e);
            }
        }
        if (!open(m)) {
            String err = makeAccessible(m);
            if (err != null) {
                return new Entry(new Method[]{m}, null, Reason.INACCESSIBLE,
                        "Cannot access " + describe(clazz, "method " + name + "()") + ": " + err);
            }
        }
        return new Entry(new Method[]{m}, null, null, null);
    }

    /**
     * {@link Class#getMethod}, static methods of interfaces included; null on a miss. When the methods of
     * {@code clazz} cannot be listed, the method of a supertype: an instance method if there is one, else a static one.
     *
     * @throws LinkageError when the methods of {@code clazz} cannot be listed and no readable supertype has the method
     */
    private static Method publicMethod(Class<?> clazz, String name) {
        try {
            return clazz.getMethod(name);
        } catch (NoSuchMethodException e) {
            return staticOfInterface(clazz, name);
        } catch (LinkageError unread) {
            Method staticOne = null;
            for (Class<?> t : supertypes(clazz)) {
                if (t == clazz) {
                    continue;
                }
                try {
                    Method m = t.getMethod(name);
                    if (!Modifier.isStatic(m.getModifiers())) {
                        return m;
                    }
                    if (staticOne == null) {
                        staticOne = m;
                    }
                } catch (NoSuchMethodException | LinkageError e) {
                    // try the next supertype
                }
            }
            if (staticOne == null) {
                throw unread;
            }
            return staticOne;
        }
    }

    /** Static no-arg method of an implemented interface (not inherited by {@code getMethod}), or null. */
    private static Method staticOfInterface(Class<?> clazz, String name) {
        try {
            for (Class<?> t : supertypes(clazz)) {
                if (t.isInterface()) {
                    try {
                        Method m = t.getMethod(name);
                        if (Modifier.isStatic(m.getModifiers())) {
                            return m;
                        }
                    } catch (NoSuchMethodException e) {
                        // try the next interface
                    }
                }
            }
        } catch (LinkageError e) {
            // treated as a miss; the caller's own lookup already failed
        }
        return null;
    }

    private Entry findField(Class<?> clazz, String name, boolean instanceOnly) {
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            Field f;
            try {
                f = c.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                continue;
            } catch (LinkageError e) {
                return linkage(clazz, "field " + name, e);
            }
            if (instanceOnly && Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            boolean finalInstance = Modifier.isFinal(f.getModifiers()) && !Modifier.isStatic(f.getModifiers());
            if (finalInstance || !(Modifier.isPublic(f.getModifiers()) && openType(c))) {
                String err = makeAccessible(f);
                if (err != null) {
                    return new Entry(Entry.NO_METHODS, f, Reason.INACCESSIBLE,
                            "Cannot access " + describe(clazz, "field " + name) + ": " + err);
                }
            }
            return new Entry(Entry.NO_METHODS, f, null, null);
        }
        return miss();
    }

    /**
     * A class whose declared methods cannot be listed (a signature of one of them names a missing type, as of an
     * optional library) is left out; the lookup fails only when no other class or interface has the method.
     */
    private Entry findMethods(Class<?> clazz, String name, int arity) {
        String what = "method " + name + "/" + arity;
        List<Method> out = new ArrayList<Method>();
        Set<String> seen = new HashSet<String>();
        LinkageError unread = null;
        Set<Class<?>> skipped = new HashSet<Class<?>>(); // each is tried once: the JDK looks the type up again
        try {
            for (Class<?> t : supertypes(clazz)) {
                if (openType(t)) {
                    try {
                        collect(t, name, arity, true, out, seen);
                    } catch (LinkageError e) {
                        unread = e;
                        skipped.add(t);
                    }
                }
            }
        } catch (LinkageError e) {
            return linkage(clazz, what, e);
        }
        String failure = null;
        for (Class<?> t = clazz; t != null; t = t.getSuperclass()) {
            List<Method> found = new ArrayList<Method>();
            if (skipped.contains(t)) {
                continue;
            }
            try {
                collect(t, name, arity, false, found, seen);
            } catch (LinkageError e) {
                unread = e;
            }
            for (Method m : found) {
                String err = makeAccessible(m);
                if (err == null) {
                    out.add(m);
                } else if (failure == null) {
                    failure = err;
                }
            }
        }
        if (!out.isEmpty()) {
            return new Entry(out.toArray(new Method[0]), null, null, null);
        }
        if (unread != null) {
            return linkage(clazz, what, unread);
        }
        return failure != null ? inaccessible(clazz, what, failure) : miss();
    }

    /**
     * Adds the declared instance methods of {@code t} matching name and arity: public ones when {@code open},
     * otherwise all that are not in {@code seen}; bridges after real methods; more specific overloads first.
     */
    private static void collect(Class<?> t, String name, int arity, boolean open, List<Method> out, Set<String> seen) {
        List<Method> real = new ArrayList<Method>();
        List<Method> bridges = new ArrayList<Method>();
        for (Method m : t.getDeclaredMethods()) {
            int mod = m.getModifiers();
            if (!m.getName().equals(name) || m.getParameterTypes().length != arity || Modifier.isStatic(mod)
                    || (open && !Modifier.isPublic(mod)) || (!open && m.isBridge())) {
                continue;
            }
            if (seen.add(Arrays.toString(m.getParameterTypes()))) {
                insertBySpecificity(m.isBridge() ? bridges : real, m);
            }
        }
        out.addAll(real);
        out.addAll(bridges);
    }

    private static void insertBySpecificity(List<Method> list, Method m) {
        for (int i = 0; i < list.size(); i++) {
            if (moreSpecific(m.getParameterTypes(), list.get(i).getParameterTypes())) {
                list.add(i, m);
                return;
            }
        }
        list.add(m);
    }

    private static boolean moreSpecific(Class<?>[] a, Class<?>[] b) {
        for (int i = 0; i < a.length; i++) {
            if (!b[i].isAssignableFrom(a[i])) {
                return false;
            }
        }
        return !Arrays.equals(a, b);
    }
}
