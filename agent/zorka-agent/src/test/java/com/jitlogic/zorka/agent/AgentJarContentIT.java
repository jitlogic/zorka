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
package com.jitlogic.zorka.agent;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.Assert.*;

/**
 * The shaded agent jar holds exactly the relocated packages of the baseline ({@code relocated-packages.txt}, taken
 * from the agent jar of the earlier relocation tool), nothing outside {@code com/jitlogic/zorka/}, no unrelocated slf4j
 * binding, and no class file newer than Java 8.
 */
public class AgentJarContentIT {

    private static final String ZORKA = "com/jitlogic/zorka/";

    private static final String DEPS = ZORKA + "deps/";

    private static final int JAVA_8 = 52;

    private static List<String> entries() throws Exception {
        List<String> rslt = new ArrayList<String>();
        try (JarFile jf = new JarFile(AgentFork.agentJar())) {
            for (Enumeration<JarEntry> e = jf.entries(); e.hasMoreElements(); ) {
                rslt.add(e.nextElement().getName());
            }
        }
        return rslt;
    }

    private static Set<String> baseline() throws Exception {
        Set<String> rslt = new TreeSet<String>();
        try (InputStream is = AgentJarContentIT.class.getResourceAsStream("/relocated-packages.txt")) {
            assertNotNull("relocated-packages.txt is not on the test classpath", is);
            BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            for (String line = r.readLine(); line != null; line = r.readLine()) {
                if (!line.trim().isEmpty()) {
                    rslt.add(line.trim());
                }
            }
        }
        return rslt;
    }

    private static List<String> classes(List<String> entries) {
        List<String> rslt = new ArrayList<String>();
        for (String e : entries) {
            if (e.endsWith(".class")) {
                rslt.add(e);
            }
        }
        return rslt;
    }

    @Test
    public void testRelocatedPackagesEqualBaseline() throws Exception {
        Set<String> actual = new TreeSet<String>();
        for (String c : classes(entries())) {
            if (c.startsWith(DEPS)) {
                actual.add(c.substring(0, c.lastIndexOf('/')).replace('/', '.'));
            }
        }

        assertEquals("packages under " + DEPS + " (expected: the baseline in relocated-packages.txt)", baseline(), actual);
    }

    @Test
    public void testEveryClassIsUnderZorkaPackage() throws Exception {
        List<String> stray = new ArrayList<String>();
        for (String c : classes(entries())) {
            if (!c.startsWith(ZORKA)) {
                stray.add(c);
            }
        }

        assertEquals("classes outside " + ZORKA, Collections.<String>emptyList(), stray);
    }

    @Test
    public void testNoPackagesOfDroppedJars() throws Exception {
        List<String> found = new ArrayList<String>();
        for (String e : entries()) {
            if (e.startsWith(ZORKA + "cbor/") || e.startsWith(ZORKA + "net/") || e.startsWith(DEPS + "libsnmp/")) {
                found.add(e);
            }
        }

        assertEquals("entries of the old cbor/net/snmp jars", Collections.<String>emptyList(), found);
    }

    @Test
    public void testNoUnrelocatedSlf4jBinding() throws Exception {
        List<String> found = new ArrayList<String>();
        for (String e : entries()) {
            if (e.contains("StaticLoggerBinder") || e.startsWith("META-INF/services/org.slf4j.")) {
                found.add(e);
            }
        }

        assertEquals("unrelocated slf4j binding", Collections.<String>emptyList(), found);
    }

    @Test
    public void testRelocatedServiceFileNamesZorkaProvider() throws Exception {
        String name = "META-INF/services/com.jitlogic.zorka.deps.slf4j.spi.SLF4JServiceProvider";
        try (JarFile jf = new JarFile(AgentFork.agentJar())) {
            JarEntry e = jf.getJarEntry(name);
            assertNotNull(name + " is missing", e);
            try (InputStream is = jf.getInputStream(e)) {
                BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                List<String> lines = new ArrayList<String>();
                for (String line = r.readLine(); line != null; line = r.readLine()) {
                    if (!line.trim().isEmpty() && !line.trim().startsWith("#")) {
                        lines.add(line.trim());
                    }
                }
                assertEquals(Collections.singletonList("com.jitlogic.zorka.deps.slf4j.impl.ZorkaServiceProvider"),
                        lines);
            }
        }
    }

    @Test
    public void testNoClassNewerThanJava8() throws Exception {
        List<String> newer = new ArrayList<String>();
        try (JarFile jf = new JarFile(AgentFork.agentJar())) {
            for (String c : classes(entries())) {
                try (DataInputStream in = new DataInputStream(jf.getInputStream(jf.getEntry(c)))) {
                    in.readInt(); // magic
                    in.readUnsignedShort(); // minor version
                    int major = in.readUnsignedShort();
                    if (major > JAVA_8) {
                        newer.add(c + " " + major);
                    }
                }
            }
        }

        assertEquals("class files above version " + JAVA_8 + " (Java 8)", Collections.<String>emptyList(), newer);
    }
}
