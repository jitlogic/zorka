/*
 * Copyright 2026 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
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
package com.jitlogic.zorka.core.spy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Class files of classes loaded before the start, for annotations that the JVM does not keep. Holds no class strongly,
 * and only the files that have such annotations.
 */
public final class OriginalClassFiles {

    private static final Logger log = LoggerFactory.getLogger(OriginalClassFiles.class);

    /** Start of the names of the attributes that the JVM drops. */
    private static final byte[] DROPPED = "RuntimeInvisible".getBytes(StandardCharsets.US_ASCII);

    private final Map<Class<?>, byte[]> files = Collections.synchronizedMap(new WeakHashMap<Class<?>, byte[]>());

    /**
     * Reads the file of a class through its class loader, which is the application's code: never called from a
     * transformer or under a lock of the Agent. A file that cannot be read is named at {@code DEBUG}.
     */
    public void remember(Class<?> clazz) {
        try {
            byte[] file = read(clazz);
            if (file == null) {
                log.debug("No class file of {}: not found by its class loader", clazz.getName());
            } else if (AnnotationDefinitions.contains(file, DROPPED)) {
                files.put(clazz, file);
            }
        } catch (Throwable e) {
            log.debug("No class file of {}: {}", clazz.getName(), e.toString());
        }
    }

    /** @return the class file, or null */
    byte[] get(Class<?> clazz) {
        return files.get(clazz);
    }

    /** @return null when there is none */
    private static byte[] read(Class<?> clazz) throws IOException {
        ClassLoader loader = clazz.getClassLoader();
        if (loader == null) {
            return null;
        }
        try (InputStream in = loader.getResourceAsStream(clazz.getName().replace('.', '/') + ".class")) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
