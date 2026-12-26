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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Forks the test JDK; shared by the integration tests of the packaged jars of the Agent, also those of other modules
 * (test jar).
 */
public final class AgentFork {

    /** Exit status and merged stdout/stderr of a fork, with the command and the agent log tail for messages. */
    public static final class Result {
        public final boolean finished;
        public final int exitCode;
        public final String output;
        public final String diag;

        Result(boolean finished, int exitCode, String output, String diag) {
            this.finished = finished;
            this.exitCode = exitCode;
            this.output = output;
            this.diag = diag;
        }
    }

    private AgentFork() {
    }

    /** The packaged jar of the module that runs the test: the system property {@code agent.jar}. */
    public static File agentJar() {
        String path = System.getProperty("agent.jar");
        assertNotNull("system property agent.jar is not set", path);
        File jar = new File(path);
        assertTrue("agent jar not found: " + jar, jar.isFile());
        return jar;
    }

    /** Creates an empty directory {@code <group>/<name>} below the target directory of {@link #agentJar()}. */
    public static Path newDir(String group, String name) throws IOException {
        Path dir = agentJar().getParentFile().toPath().resolve(group).resolve(name);
        if (Files.exists(dir)) {
            try (Stream<Path> files = Files.walk(dir)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        return Files.createDirectories(dir);
    }

    /**
     * Creates a clean agent home {@code target/<group>/<name>} with the agent jar as {@code zorka.jar} and the given
     * {@code zorka.properties}.
     */
    public static Path newHome(String group, String name, String properties) throws IOException {
        Path home = newDir(group, name);
        Files.createDirectories(home.resolve("log"));
        Files.copy(agentJar().toPath(), home.resolve("zorka.jar"), StandardCopyOption.REPLACE_EXISTING);
        Files.write(home.resolve("zorka.properties"), properties.getBytes(StandardCharsets.UTF_8));
        return home;
    }

    /** Runs {@code java -javaagent:<home>/zorka.jar=<home> <args>} and waits up to 120 s. */
    public static Result run(Path home, List<String> args) throws Exception {
        List<String> jvmArgs = new ArrayList<String>();
        jvmArgs.add("-javaagent:" + home.resolve("zorka.jar") + "=" + home);
        jvmArgs.addAll(args);
        return fork(jvmArgs, home.resolve("log").resolve("zorka.log"));
    }

    /**
     * Runs {@code java <jvmArgs>} and waits up to 120 s.
     *
     * @param log the agent's log file, whose last lines go into the diagnostics if the run wrote it
     */
    public static Result fork(List<String> jvmArgs, Path log) throws Exception {
        return fork(jvmArgs, log, null);
    }

    /** As {@link #fork(List, Path)}, with a working directory; null for that of the calling JVM. */
    public static Result fork(List<String> jvmArgs, Path log, Path dir) throws Exception {
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.addAll(jvmArgs);
        Process p = new ProcessBuilder(cmd).directory(dir != null ? dir.toFile() : null)
                .redirectErrorStream(true).start();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream is = p.getInputStream()) {
                byte[] buf = new byte[4096];
                for (int n = is.read(buf); n >= 0; n = is.read(buf)) {
                    synchronized (out) {
                        out.write(buf, 0, n);
                    }
                }
            } catch (IOException e) {
                // process killed
            }
        });
        reader.setDaemon(true);
        reader.start();
        boolean finished = p.waitFor(120, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly().waitFor();
        }
        reader.join(5000);
        String output;
        synchronized (out) {
            output = new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
        String diag = "command: " + cmd + "\noutput:\n" + output + logTail(log);
        return new Result(finished, p.exitValue(), output, diag);
    }

    static String logTail(Path log) throws IOException {
        if (!Files.isRegularFile(log)) {
            return "";
        }
        List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
        return "\nlast lines of " + log + ":\n"
                + String.join("\n", lines.subList(Math.max(0, lines.size() - 50), lines.size()));
    }
}
