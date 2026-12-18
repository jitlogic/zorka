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

package com.jitlogic.zorka.core.test.dyn;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Class loader of the Dyn class loading tests: defines fake classes from bytes, records every class name
 * requested through {@code loadClass}, and refuses (ClassNotFoundException) the names it was told to. The bytes of
 * the classes it defines are served as resources, like a real application loader does.
 */
public class RecordingClassLoader extends ClassLoader {

    private final Set<String> refused;

    private final List<String> requests = new CopyOnWriteArrayList<String>();

    public RecordingClassLoader(ClassLoader parent, String... refused) {
        super(parent);
        this.refused = new HashSet<String>(Arrays.asList(refused));
    }

    private final Map<String, byte[]> defined = new ConcurrentHashMap<String, byte[]>();

    public Class<?> define(String name, byte[] bytes) {
        defined.put(name.replace('.', '/') + ".class", bytes);
        return defineClass(name, bytes, 0, bytes.length);
    }

    /** Binary names of the classes defined here. */
    public Set<String> definedNames() {
        Set<String> r = new HashSet<String>();
        for (String res : defined.keySet()) {
            r.add(res.substring(0, res.length() - ".class".length()).replace('/', '.'));
        }
        return r;
    }

    @Override
    public InputStream getResourceAsStream(String name) {
        byte[] b = defined.get(name);
        return b != null ? new ByteArrayInputStream(b) : super.getResourceAsStream(name);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        requests.add(name);
        if (refused.contains(name)) {
            throw new ClassNotFoundException(name + " (refused by RecordingClassLoader)");
        }
        return super.loadClass(name, resolve);
    }

    /** Names requested so far, in order, repeated requests included. */
    public List<String> requests() {
        return Collections.unmodifiableList(requests);
    }

    public int requestsFor(String name) {
        int n = 0;
        for (String r : requests) {
            if (r.equals(name)) {
                n++;
            }
        }
        return n;
    }
}
