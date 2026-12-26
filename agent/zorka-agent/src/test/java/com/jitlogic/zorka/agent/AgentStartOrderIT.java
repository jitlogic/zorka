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

import com.jitlogic.zorka.agent.early.EarlyCatalog;
import com.jitlogic.zorka.agent.early.EarlyProbeModule;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The agent registers its transformer before it starts the Modules, so a Module listed in {@code modules} gets its
 * Probes on classes that were loaded before the agent.
 */
public class AgentStartOrderIT {

    private static final String PROPERTIES = "zabbix = no\nextensions = early\nmodules = init, early/probe\n";

    @Test
    public void listedModuleProbesAClassLoadedBeforeTheAgent() throws Exception {
        Start s = start("early-class", PROPERTIES, 20);

        assertEquals("Module created\n" + s.diag, 1, s.count("Module created: early/probe"));
        assertTrue("no call of the Probe\n" + s.diag, s.outputLines.contains(EarlyProbeApp.SEEN));
        assertTrue("no SpyContext of EARLY_PROBE\n" + s.diag, s.log.stream().anyMatch(
                l -> l.contains("NEW: SpyContext") && l.contains("name=EARLY_PROBE")));
    }

    @Test
    public void loggersStartOnceAndKeepEarlyMessages() throws Exception {
        Start s = start("loggers", PROPERTIES, 20);

        assertEquals("start of the loggers\n" + s.diag, 1, s.count("Starting ZORKA agent"));
        assertEquals("message from before the loggers\n" + s.diag, 1, s.count("Enabling spy retransformer"));
        assertEquals("log files\n" + s.diag, Collections.singletonList("zorka.log"), s.logFiles);
    }

    @Test
    public void withSpyOffModulesStartWithoutATransformer() throws Exception {
        Start s = start("spy-off", PROPERTIES + "spy = no\n", 3);

        assertEquals("Module created\n" + s.diag, 1, s.count("Module created: early/probe"));
        assertTrue("a Probe without a transformer\n" + s.diag, s.outputLines.contains(EarlyProbeApp.NOT_SEEN));
        assertEquals("SpyContext without a transformer\n" + s.diag, 0, s.count("NEW: SpyContext"));
        assertFalse("JDK packages opened\n" + s.diag, s.outputLines.stream().anyMatch(
                l -> l.contains("ZORKA: opened")));
    }

    /** What one start of the agent with the fixture Extension and {@link EarlyProbeApp} left behind. */
    private static final class Start {
        final List<String> outputLines;
        final List<String> log;
        final List<String> logFiles;
        final String diag;

        Start(AgentFork.Result r, Path logDir) throws IOException {
            outputLines = Arrays.asList(r.output.split("\\r?\\n"));
            log = Files.readAllLines(logDir.resolve("zorka.log"), StandardCharsets.UTF_8);
            try (Stream<Path> files = Files.list(logDir)) {
                logFiles = files.map(f -> f.getFileName().toString()).sorted().collect(Collectors.toList());
            }
            diag = r.diag;
        }

        long count(String text) {
            return log.stream().filter(l -> l.contains(text)).count();
        }
    }

    private static Start start(String name, String properties, int seconds) throws Exception {
        Path home = AgentFork.newHome("start-order", name, properties);
        writeExtension(home.resolve("ext").resolve("early.jar"));
        Path logDir = home.resolve("log");

        AgentFork.Result r = AgentFork.run(home, Arrays.asList("-cp", testClasses().getPath(),
                EarlyProbeApp.class.getName(), logDir.resolve("zorka.log").toString(), String.valueOf(seconds)));

        assertTrue("JVM did not exit within 120 s\n" + r.diag, r.finished);
        assertEquals("exit code\n" + r.diag, 0, r.exitCode);
        return new Start(r, logDir);
    }

    private static File testClasses() throws Exception {
        return new File(EarlyProbeApp.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    /** Writes the classes of the package {@code early} as an Extension jar. */
    private static void writeExtension(Path jar) throws Exception {
        Manifest mf = new Manifest();
        Attributes attrs = mf.getMainAttributes();
        attrs.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attrs.putValue("Zorka-Extension-Id", "early");
        attrs.putValue("Zorka-Extension-Version", "1.0");
        attrs.putValue("Zorka-Extension-Catalog", EarlyCatalog.class.getName());
        attrs.putValue("Zorka-Api-Version", "1.0");

        String path = EarlyProbeModule.class.getPackage().getName().replace('.', '/');
        List<Path> classes = new ArrayList<Path>();
        try (Stream<Path> files = Files.list(testClasses().toPath().resolve(path))) {
            files.sorted().forEach(classes::add);
        }
        Files.createDirectories(jar.getParent());
        try (OutputStream os = Files.newOutputStream(jar); JarOutputStream jos = new JarOutputStream(os, mf)) {
            for (Path c : classes) {
                jos.putNextEntry(new JarEntry(path + "/" + c.getFileName()));
                jos.write(Files.readAllBytes(c));
                jos.closeEntry();
            }
        }
    }
}
