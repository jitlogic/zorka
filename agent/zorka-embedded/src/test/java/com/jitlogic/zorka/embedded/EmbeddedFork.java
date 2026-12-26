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

import com.example.embedded.App;
import com.jitlogic.zorka.agent.AgentFork;
import com.jitlogic.zorka.agent.ExtensionJar;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.embedded.fork.AppMain;
import com.jitlogic.zorka.embedded.fork.TestLauncher;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;

import static org.junit.Assert.*;

/**
 * Runs an application of the package {@code com.example.embedded} in a JVM with {@link TestLauncher} and without
 * Spring. The application decides when it starts the packaged Runtime.
 */
final class EmbeddedFork {

    private static final String SLF4J_PROVIDER =
            "META-INF/services/com.jitlogic.zorka.deps.slf4j.spi.SLF4JServiceProvider";

    /** What the forked JVM left. */
    static final class Run {
        /** All lines of the output but the warnings of the JVM itself. */
        final List<String> lines;
        /** Names of the files in the working and the home directory. */
        final List<String> files;
        /** Command and output, for messages of failures. */
        final String diag;
        /** The fork as it ended. */
        final AgentFork.Result result;

        private Run(List<String> lines, List<String> files, AgentFork.Result result) {
            this.lines = lines;
            this.files = files;
            this.diag = result.diag;
            this.result = result;
        }

        /** @return the lines that the application did not print */
        List<String> zorkaLines() {
            return lines.stream().filter(l -> !l.startsWith(App.PREFIX)).collect(Collectors.toList());
        }

        /** @return the value that the application printed under this name */
        String value(String name) {
            String start = App.PREFIX + name + "=";
            List<String> found = lines.stream().filter(l -> l.startsWith(start)).collect(Collectors.toList());
            assertEquals("lines of the application with " + name + "\n" + diag, 1, found.size());
            return found.get(0).substring(start.length());
        }

        /** @return the lines between the first ones that the application printed under these names */
        List<String> linesBetween(String first, String last) {
            int from = indexOf(first);
            int to = indexOf(last);
            assertTrue(first + " is not before " + last + "\n" + diag, from >= 0 && from < to);
            return lines.subList(from + 1, to);
        }

        private int indexOf(String name) {
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).startsWith(App.PREFIX + name + "=")) {
                    return i;
                }
            }
            return -1;
        }

        void assertValue(String name, String expected) {
            assertEquals(name + "\n" + diag, expected, value(name));
        }
    }

    private final Path dir;
    private final Class<?> main;
    private final Properties settings = new Properties();
    private final List<String> jvmArgs = new ArrayList<String>();
    private final List<String> appArgs = new ArrayList<String>();
    private final List<String> appJars = new ArrayList<String>();
    private final Map<String, byte[]> appClasses = new LinkedHashMap<String, byte[]>();
    private Path standaloneHome;

    /**
     * @param name of the run: its files are in {@code target/embedded-fork/<name>}
     * @param main the application
     */
    EmbeddedFork(String name, Class<?> main) throws IOException {
        this.dir = AgentFork.newDir("embedded-fork", name);
        this.main = main;
        settings.setProperty(TestLauncher.RUNTIME, AgentFork.agentJar().getPath());
    }

    /** The directory of the run. */
    Path dir() {
        return dir;
    }

    /** A {@code zorka.*} property of the start request. */
    EmbeddedFork property(String name, String value) {
        return request(EmbeddedAgent.PROPERTIES + "/" + name, value);
    }

    /** @param key a key of the start request, for a map with {@code /} and the key of the entry */
    EmbeddedFork request(String key, String value) {
        settings.setProperty(key, value);
        return this;
    }

    EmbeddedFork jvmArgs(String... args) {
        jvmArgs.addAll(Arrays.asList(args));
        return this;
    }

    EmbeddedFork appArgs(String... args) {
        appArgs.addAll(Arrays.asList(args));
        return this;
    }

    /** A further jar for the application's class loader. */
    EmbeddedFork appJar(String path) {
        appJars.add(path);
        return this;
    }

    /** A further class in the application's directory. */
    EmbeddedFork appClass(String name, byte[] classFile) {
        appClasses.put(name, classFile);
        return this;
    }

    /** Adds a fixture Extension, the classes of the catalog's package, in a directory of its own. */
    EmbeddedFork extension(String id, Class<? extends ModuleCatalog> catalog) throws Exception {
        Path jar = dir.resolve("ext").resolve(id + ".jar");
        ExtensionJar.write(jar, id, catalog);
        return property("zorka.extensions", id).property("zorka.ext.dir", jar.getParent().toString());
    }

    /** Starts a copy of the Runtime in which this class is missing. */
    EmbeddedFork runtimeWithout(Class<?> missing) throws IOException {
        String entry = missing.getName().replace('.', '/') + ".class";
        Path copy = Files.copy(AgentFork.agentJar().toPath(), dir.resolve("runtime.jar"));
        try (FileSystem jar = FileSystems.newFileSystem(copy, (ClassLoader) null)) {
            Files.delete(jar.getPath(entry));
        }
        settings.setProperty(TestLauncher.RUNTIME, copy.toString());
        return this;
    }

    /** Attaches the Standalone Agent, before the launcher, with these {@code zorka.properties}. */
    EmbeddedFork standalone(String properties) throws IOException {
        standaloneHome = Files.createDirectories(dir.resolve("standalone"));
        Files.createDirectories(standaloneHome.resolve("log"));
        String jar = System.getProperty("standalone.jar");
        assertNotNull("system property standalone.jar is not set", jar);
        // the name that its Boot-Class-Path has
        Files.copy(new File(jar).toPath(), standaloneHome.resolve("zorka.jar"));
        Files.write(standaloneHome.resolve("zorka.properties"), properties.getBytes(StandardCharsets.UTF_8));
        return this;
    }

    /** Runs the application to its end; fails unless its exit code is 0. */
    Run run() throws Exception {
        Path launcher = launcherJar();
        Path app = applicationDir();
        Path work = Files.createDirectories(dir.resolve("work"));
        Path home = Files.createDirectories(dir.resolve("home"));
        Path request = dir.resolve("start.properties");
        try (OutputStream out = Files.newOutputStream(request)) {
            settings.store(out, null);
        }

        List<String> args = new ArrayList<String>();
        if (standaloneHome != null) {
            args.add("-javaagent:" + standaloneHome.resolve("zorka.jar") + "=" + standaloneHome);
        }
        args.add("-javaagent:" + launcher + "=" + request);
        args.add("-Duser.home=" + home);
        args.addAll(jvmArgs);
        args.add("-cp");
        args.add(launcher.toString());
        args.add(AppMain.class.getName());
        args.add(app + appJars.stream().map(j -> File.pathSeparator + j).collect(Collectors.joining()));
        args.add(main.getName());
        args.addAll(appArgs);

        Path log = (standaloneHome != null ? standaloneHome : dir).resolve("log").resolve("zorka.log");
        AgentFork.Result r = AgentFork.fork(args, log, work);
        assertTrue("JVM did not exit within 120 s\n" + r.diag, r.finished);
        assertEquals("exit code\n" + r.diag, 0, r.exitCode);

        List<String> lines = Stream.of(r.output.split("\\r?\\n"))
                .filter(l -> !l.isEmpty() && !l.contains(" VM warning: ")).collect(Collectors.toList());
        List<String> files = new ArrayList<String>();
        for (Path d : new Path[] {work, home}) {
            try (Stream<Path> found = Files.walk(d)) {
                found.filter(p -> !p.equals(d)).forEach(p -> files.add(dir.relativize(p).toString()));
            }
        }
        return new Run(lines, files, r);
    }

    /** The launcher, and for the Agent's slf4j, which asks the system loader, the name of its provider. */
    private Path launcherJar() throws Exception {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Premain-Class", TestLauncher.class.getName());
        attributes.putValue("Can-Retransform-Classes", "true");
        Path jar = dir.resolve("launcher.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest);
             JarFile runtime = new JarFile(AgentFork.agentJar())) {
            Path classes = testClasses();
            for (Path file : filesIn(classes.resolve(packagePath(TestLauncher.class)))) {
                out.putNextEntry(new ZipEntry(classes.relativize(file).toString().replace(File.separatorChar, '/')));
                Files.copy(file, out);
            }
            ZipEntry provider = runtime.getEntry(SLF4J_PROVIDER);
            assertNotNull("not in the Runtime: " + SLF4J_PROVIDER, provider);
            out.putNextEntry(new ZipEntry(SLF4J_PROVIDER));
            try (InputStream in = runtime.getInputStream(provider)) {
                byte[] buf = new byte[1024];
                for (int n = in.read(buf); n >= 0; n = in.read(buf)) {
                    out.write(buf, 0, n);
                }
            }
        }
        return jar;
    }

    /** The application's classes, in a directory. */
    private Path applicationDir() throws Exception {
        Path app = dir.resolve("app");
        Path classes = testClasses();
        for (Path file : filesIn(classes.resolve(packagePath(App.class)))) {
            Path copy = app.resolve(classes.relativize(file));
            Files.createDirectories(copy.getParent());
            Files.copy(file, copy);
        }
        for (Map.Entry<String, byte[]> added : appClasses.entrySet()) {
            Path file = app.resolve(added.getKey().replace('.', '/') + ".class");
            Files.createDirectories(file.getParent());
            Files.write(file, added.getValue());
        }
        return app;
    }

    private static String packagePath(Class<?> type) {
        return type.getPackage().getName().replace('.', '/');
    }

    private static Path testClasses() throws Exception {
        return new File(EmbeddedFork.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toPath();
    }

    private static List<Path> filesIn(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).collect(Collectors.toList());
        }
    }
}
