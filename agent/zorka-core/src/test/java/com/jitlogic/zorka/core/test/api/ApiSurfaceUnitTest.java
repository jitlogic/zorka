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

package com.jitlogic.zorka.core.test.api;

import com.jitlogic.zorka.api.ApiVersion;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.*;
import java.net.URISyntaxException;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.Assert.*;

/**
 * The zorka-api artifact is self-contained: Java 8 class files, and every public or protected member names
 * only JDK types and types of the API package.
 */
public class ApiSurfaceUnitTest {

    private static final String API_PACKAGE = "com.jitlogic.zorka.api.";

    @Test
    public void testApiVersionIsOnePointZero() {
        assertEquals("1.0", ApiVersion.string());
    }

    @Test
    public void testAllApiClassesAreJava8Bytecode() throws Exception {
        List<String> names = apiClassNames();
        assertFalse("API classes should be found", names.isEmpty());
        for (String name : names) {
            String path = name.replace('.', '/') + ".class";
            try (InputStream is = ApiVersion.class.getClassLoader().getResourceAsStream(path)) {
                assertNotNull(path, is);
                byte[] head = new byte[8];
                int n = 0;
                while (n < head.length) {
                    int r = is.read(head, n, head.length - n);
                    assertTrue(path, r > 0);
                    n += r;
                }
                int major = ((head[6] & 0xff) << 8) | (head[7] & 0xff);
                assertEquals("class file major version of " + name, 52, major);
            }
        }
    }

    @Test
    public void testApiMembersNameOnlyJdkAndApiTypes() throws Exception {
        List<String> violations = new ArrayList<>();
        for (String name : apiClassNames()) {
            Class<?> c = Class.forName(name, false, ApiVersion.class.getClassLoader());
            if (!Modifier.isPublic(c.getModifiers()) && !Modifier.isProtected(c.getModifiers())) continue;
            String where = name;
            check(where + " (superclass)", c.getGenericSuperclass(), violations);
            for (Type t : c.getGenericInterfaces()) check(where + " (interface)", t, violations);
            for (TypeVariable<?> tv : c.getTypeParameters()) check(where + " (type parameter)", tv, violations);
            for (Field f : c.getDeclaredFields()) {
                if (f.isSynthetic() || !visible(f.getModifiers())) continue;
                check(where + "." + f.getName(), f.getGenericType(), violations);
            }
            for (Constructor<?> k : c.getDeclaredConstructors()) {
                if (k.isSynthetic() || !visible(k.getModifiers())) continue;
                checkExecutable(where + ".<init>", k, violations);
            }
            for (Method m : c.getDeclaredMethods()) {
                if (m.isSynthetic() || !visible(m.getModifiers())) continue;
                checkExecutable(where + "." + m.getName(), m, violations);
                check(where + "." + m.getName() + " (return)", m.getGenericReturnType(), violations);
            }
        }
        assertTrue("API members naming non-JDK, non-API types: " + violations, violations.isEmpty());
    }

    private static boolean visible(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static void checkExecutable(String where, Executable e, List<String> violations) {
        for (Type t : e.getGenericParameterTypes()) check(where + " (parameter)", t, violations);
        for (Type t : e.getGenericExceptionTypes()) check(where + " (throws)", t, violations);
        for (TypeVariable<?> tv : e.getTypeParameters()) check(where + " (type parameter)", tv, violations);
    }

    private static void check(String where, Type t, List<String> violations) {
        check(where, t, violations, new ArrayList<Type>());
    }

    private static void check(String where, Type t, List<String> violations, List<Type> seen) {
        if (t == null || seen.contains(t)) return;
        seen.add(t);
        if (t instanceof Class) {
            Class<?> c = (Class<?>) t;
            if (c.isArray()) {
                check(where, c.getComponentType(), violations, seen);
            } else if (!c.isPrimitive() && !c.getName().startsWith("java.") && !c.getName().startsWith(API_PACKAGE)) {
                violations.add(where + ": " + c.getName());
            }
        } else if (t instanceof ParameterizedType) {
            ParameterizedType p = (ParameterizedType) t;
            check(where, p.getRawType(), violations, seen);
            for (Type a : p.getActualTypeArguments()) check(where, a, violations, seen);
            check(where, p.getOwnerType(), violations, seen);
        } else if (t instanceof WildcardType) {
            WildcardType w = (WildcardType) t;
            for (Type b : w.getUpperBounds()) check(where, b, violations, seen);
            for (Type b : w.getLowerBounds()) check(where, b, violations, seen);
        } else if (t instanceof TypeVariable) {
            for (Type b : ((TypeVariable<?>) t).getBounds()) check(where, b, violations, seen);
        } else if (t instanceof GenericArrayType) {
            check(where, ((GenericArrayType) t).getGenericComponentType(), violations, seen);
        }
    }

    /** Class names of the zorka-api artifact: a classes directory (reactor test) or a jar (verify). */
    private static List<String> apiClassNames() throws IOException, URISyntaxException {
        CodeSource cs = ApiVersion.class.getProtectionDomain().getCodeSource();
        File location = new File(cs.getLocation().toURI());
        List<String> names = new ArrayList<>();
        if (location.isDirectory()) {
            File dir = new File(location, API_PACKAGE.replace('.', '/'));
            collect(dir, API_PACKAGE, names);
        } else {
            try (JarFile jar = new JarFile(location)) {
                Enumeration<JarEntry> en = jar.entries();
                while (en.hasMoreElements()) {
                    String n = en.nextElement().getName();
                    if (n.endsWith(".class") && n.startsWith(API_PACKAGE.replace('.', '/'))) {
                        names.add(n.substring(0, n.length() - 6).replace('/', '.'));
                    }
                }
            }
        }
        return names;
    }

    private static void collect(File dir, String prefix, List<String> names) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                collect(f, prefix + f.getName() + ".", names);
            } else if (f.getName().endsWith(".class")) {
                names.add(prefix + f.getName().substring(0, f.getName().length() - 6));
            }
        }
    }
}
