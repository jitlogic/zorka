package com.jitlogic.zorka.core.test.support;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Objects reachable from a root through instance fields and array elements, by reflection. Of the classes in
 * {@code java.util.concurrent}, which are closed to reflection, only the keys and values of maps are followed.
 */
public final class ObjectWalk {

    private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

    private ObjectWalk() {
    }

    /** Walks from {@code root}; objects in {@code stop} are neither counted nor followed. */
    public static ObjectWalk from(Object root, Object... stop) {
        ObjectWalk w = new ObjectWalk();
        Set<Object> stops = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        Collections.addAll(stops, stop);
        try {
            w.walk(root, stops);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return w;
    }

    private void walk(Object root, Set<Object> stops) throws IllegalAccessException {
        Deque<Object> todo = new ArrayDeque<Object>();
        todo.add(root);
        while (!todo.isEmpty()) {
            Object o = todo.poll();
            if (stops.contains(o) || o instanceof Class || !seen.add(o)) continue;
            Class<?> c = o.getClass();
            if (c.isArray()) {
                if (!c.getComponentType().isPrimitive()) {
                    for (int i = 0; i < Array.getLength(o); i++) {
                        if (Array.get(o, i) != null) todo.add(Array.get(o, i));
                    }
                }
                continue;
            }
            if (o instanceof String) continue;
            if (c.getName().startsWith("java.util.concurrent.")) {
                if (o instanceof Map) {
                    todo.addAll(((Map<?, ?>) o).keySet());
                    todo.addAll(((Map<?, ?>) o).values());
                }
                continue;
            }
            for (; c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    f.setAccessible(true);
                    if (f.get(o) != null) todo.add(f.get(o));
                }
            }
        }
    }

    public int size() {
        return seen.size();
    }

    public Collection<Object> objects() {
        return seen;
    }

    /** @return the objects that are instances of {@code type} */
    public List<Object> instancesOf(Class<?> type) {
        List<Object> found = new ArrayList<Object>();
        for (Object o : seen) {
            if (type.isInstance(o)) found.add(o);
        }
        return found;
    }
}
