/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.core.test.spy.support.hierarchy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Class loader of hierarchy matcher tests: serves the bytes of fixture classes as resources, hides the classes
 * listed as missing and counts every {@code loadClass} call. Fixture classes are defined here (child first) on
 * request only; anything else is delegated to the parent.
 */
public class CountingClassLoader extends ClassLoader {

    public static final String FIXTURE_PKG = "com.jitlogic.zorka.core.test.spy.support.hierarchy.";

    private final AtomicInteger loads = new AtomicInteger();
    private final Set<String> missing = new HashSet<String>();
    private final Set<String> unreadable = new HashSet<String>();

    public CountingClassLoader(ClassLoader parent, String... missingClasses) {
        super(parent);
        for (String m : missingClasses) {
            missing.add(FIXTURE_PKG + m);
        }
    }

    /** Makes the class bytes of given fixture classes unavailable as resources, the classes stay loadable. */
    public CountingClassLoader hideBytesOf(String... classes) {
        for (String c : classes) {
            unreadable.add(FIXTURE_PKG + c);
        }
        return this;
    }

    /** Number of {@code loadClass} calls so far. */
    public int loadCount() {
        return loads.get();
    }

    /** True if this loader has already defined the class (does not load it). */
    public boolean isLoaded(String className) {
        return findLoadedClass(className) != null;
    }

    /** Bytes of a fixture class, read from the test class path. */
    public byte[] bytesOf(String className) throws IOException {
        InputStream is = getParent().getResourceAsStream(className.replace('.', '/') + ".class");
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            is.close();
        }
    }

    @Override
    public InputStream getResourceAsStream(String name) {
        if (name.endsWith(".class")) {
            String cn = name.substring(0, name.length() - 6).replace('/', '.');
            if (missing.contains(cn) || unreadable.contains(cn)) {
                return null;
            }
        }
        return super.getResourceAsStream(name);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        loads.incrementAndGet();
        if (name.startsWith(FIXTURE_PKG)) {
            if (missing.contains(name)) {
                throw new ClassNotFoundException(name);
            }
            synchronized (this) {
                Class<?> c = findLoadedClass(name);
                if (c == null) {
                    try {
                        byte[] b = bytesOf(name);
                        c = defineClass(name, b, 0, b.length);
                    } catch (IOException e) {
                        throw new ClassNotFoundException(name, e);
                    }
                }
                return c;
            }
        }
        return super.loadClass(name, resolve);
    }
}
