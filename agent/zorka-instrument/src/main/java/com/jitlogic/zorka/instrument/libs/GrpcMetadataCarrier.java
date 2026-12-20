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

import com.jitlogic.zorka.api.CarrierAccess;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * {@link CarrierAccess} on grpc-java's {@code io.grpc.Metadata}: {@code get} is {@code Metadata.get(Key)} (the last
 * value of the header), {@code set} is {@code Metadata.put(Key, value)} (appends). The {@code Metadata.Key} of a header
 * name is made once per {@code Metadata} class and name with {@code Key.of(name, ASCII_STRING_MARSHALLER)}, through
 * public reflection on the carrier's own class: no class is looked up by name and nothing is made accessible. The
 * members are kept per class in a {@link ClassValue}, which does not keep the class alive. Any failure (a carrier
 * that is not a {@code Metadata}, a missing member, an exception of {@code Metadata}) throws out of {@code get} and
 * {@code set}, so the tracer skips the carrier.
 */
public final class GrpcMetadataCarrier implements CarrierAccess {

    /** The members of one {@code Metadata} class and its keys by header name. */
    private static final class Access {
        private final Method get;
        private final Method put;
        private final Method keyOf;
        private final Object marshaller;
        private final ConcurrentMap<String, Object> keys = new ConcurrentHashMap<String, Object>();

        Access(Class<?> metadata) throws ReflectiveOperationException {
            java.lang.reflect.Field m = metadata.getField("ASCII_STRING_MARSHALLER");
            if (!Modifier.isStatic(m.getModifiers())) {
                throw new NoSuchFieldException(metadata.getName() + ".ASCII_STRING_MARSHALLER is not static");
            }
            marshaller = m.get(null);
            Class<?> key = null;
            for (Class<?> c : metadata.getClasses()) {
                if ("Key".equals(c.getSimpleName())) {
                    key = c;
                }
            }
            if (key == null) {
                throw new NoSuchMethodException(metadata.getName() + " has no public nested class Key");
            }
            keyOf = key.getMethod("of", String.class, m.getType());
            if (!Modifier.isStatic(keyOf.getModifiers())) {
                throw new NoSuchMethodException(key.getName() + ".of is not static");
            }
            get = metadata.getMethod("get", key);
            put = metadata.getMethod("put", key, Object.class);
        }

        Object key(String name) throws ReflectiveOperationException {
            Object k = keys.get(name);
            if (k == null) {
                k = keyOf.invoke(null, name, marshaller);
                if (k == null) {
                    throw new IllegalStateException("Key.of returned null for " + name);
                }
                Object prev = keys.putIfAbsent(name, k);
                if (prev != null) {
                    k = prev;
                }
            }
            return k;
        }
    }

    /** {@link Access} of a class, or the reason it has none. */
    private static final ClassValue<Object> ACCESS = new ClassValue<Object>() {
        @Override
        protected Object computeValue(Class<?> type) {
            try {
                return new Access(type);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return new IllegalStateException("not a gRPC Metadata: " + type.getName() + ": " + e);
            }
        }
    };

    private static Access access(Object carrier) {
        if (carrier == null) {
            throw new IllegalArgumentException("null carrier");
        }
        Object a = ACCESS.get(carrier.getClass());
        if (a instanceof Access) {
            return (Access) a;
        }
        throw new IllegalStateException(((IllegalStateException) a).getMessage());
    }

    @Override
    public String get(Object carrier, String name) {
        Access a = access(carrier);
        try {
            Object v = a.get.invoke(carrier, a.key(name));
            return v != null ? v.toString() : null;
        } catch (ReflectiveOperationException e) {
            throw unwrap(e);
        }
    }

    @Override
    public void set(Object carrier, String name, String value) {
        Access a = access(carrier);
        try {
            a.put.invoke(carrier, a.key(name), value);
        } catch (ReflectiveOperationException e) {
            throw unwrap(e);
        }
    }

    private static RuntimeException unwrap(ReflectiveOperationException e) {
        Throwable t = e instanceof InvocationTargetException ? e.getCause() : e;
        return t instanceof RuntimeException ? (RuntimeException) t : new IllegalStateException(t);
    }
}
