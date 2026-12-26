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
package com.jitlogic.zorka.embedded;

import com.jitlogic.zorka.agent.AgentFork;
import com.jitlogic.zorka.agent.AgentJarContentIT;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.Assert.*;

/**
 * The content of the Runtime jar: the tests of both jars of the Agent, and what only the Runtime must be. It holds the
 * same common code as zorka.jar, has no manifest entry that would start or place it, and stays small.
 */
public class EmbeddedJarContentIT extends AgentJarContentIT {

    /** Agent design, Sizes: 2.6 MB. */
    private static final long SIZE_LIMIT = 2600000;

    /** Where the two jars differ: the entry of each, and the copies of the POMs, the services files and manifest. */
    private static final String[] OWN = {
            "com/jitlogic/zorka/agent/", "com/jitlogic/zorka/embedded/", "META-INF/"};

    private static final String[] ABSENT_MANIFEST_ENTRIES = {
            "Premain-Class", "Agent-Class", "Launcher-Agent-Class", "Boot-Class-Path", "Main-Class"};

    /** zorka.jar, copied next to the Runtime by the build: the system property {@code standalone.jar}. */
    private static File standaloneJar() {
        String path = System.getProperty("standalone.jar");
        assertNotNull("system property standalone.jar is not set", path);
        File jar = new File(path);
        assertTrue("standalone jar not found: " + jar, jar.isFile());
        return jar;
    }

    /** The CRC of each entry of a jar that both jars have to share, by name. */
    private static Map<String, Long> commonEntries(File jar) throws IOException {
        Map<String, Long> rslt = new TreeMap<String, Long>();
        try (JarFile jf = new JarFile(jar)) {
            for (Enumeration<JarEntry> e = jf.entries(); e.hasMoreElements(); ) {
                JarEntry entry = e.nextElement();
                if (!isOwn(entry.getName())) {
                    rslt.put(entry.getName(), entry.getCrc());
                }
            }
        }
        return rslt;
    }

    private static boolean isOwn(String name) {
        for (String prefix : OWN) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void testSameCommonEntriesAsZorkaJar() throws Exception {
        File standaloneJar = standaloneJar();
        try (JarFile jf = new JarFile(standaloneJar)) {
            assertNotNull("not zorka.jar: " + standaloneJar, jf.getEntry("com/jitlogic/zorka/agent/AgentMain.class"));
        }
        Map<String, Long> standalone = commonEntries(standaloneJar);
        Map<String, Long> runtime = commonEntries(AgentFork.agentJar());

        List<String> differences = new ArrayList<String>();
        for (Map.Entry<String, Long> e : standalone.entrySet()) {
            Long crc = runtime.get(e.getKey());
            if (crc == null) {
                differences.add("only in zorka.jar: " + e.getKey());
            } else if (!crc.equals(e.getValue())) {
                differences.add("CRC differs: " + e.getKey());
            }
        }
        for (String name : runtime.keySet()) {
            if (!standalone.containsKey(name)) {
                differences.add("only in the Runtime: " + name);
            }
        }

        assertEquals("zorka.jar and the Runtime differ in their common code", Collections.<String>emptyList(),
                differences);
    }

    @Test
    public void testManifestDoesNotStartOrPlaceTheRuntime() throws Exception {
        try (JarFile jf = new JarFile(AgentFork.agentJar())) {
            Attributes attrs = jf.getManifest().getMainAttributes();
            for (String name : ABSENT_MANIFEST_ENTRIES) {
                assertNull("manifest entry " + name, attrs.getValue(name));
            }
        }
    }

    @Test
    public void testHoldsTheResourcesOfTheEmbeddedConfiguration() throws Exception {
        try (JarFile jf = new JarFile(AgentFork.agentJar())) {
            for (String name : new String[] {EmbeddedConfig.EMBEDDED_PROPERTIES, KeyMapping.KNOWN_KEYS}) {
                assertNotNull(name, jf.getEntry(name.substring(1)));
            }
        }
    }

    @Test
    public void testSizeWithinLimit() {
        long size = AgentFork.agentJar().length();

        assertTrue(AgentFork.agentJar() + " has " + size + " bytes, the limit is " + SIZE_LIMIT, size <= SIZE_LIMIT);
    }
}
