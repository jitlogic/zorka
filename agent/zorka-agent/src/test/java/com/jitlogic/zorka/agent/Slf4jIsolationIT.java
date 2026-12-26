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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * The agent's slf4j (relocated, bound to Zorka's logger factory) and the application's slf4j (bound to Logback) do not
 * see each other, in either direction, whatever the application sets in {@code -Dslf4j.provider}.
 */
public class Slf4jIsolationIT {

    private static final String PROVIDER_PROPERTY =
            "-Dslf4j.provider=ch.qos.logback.classic.spi.LogbackServiceProvider";

    private static final Pattern AGENT_LOGGER_IN_LOGBACK = Pattern.compile("(?m)^APPLOG com\\.jitlogic\\.zorka");

    private static final Pattern SLF4J_STATUS = Pattern.compile("(?m)^SLF4J\\((W|E)\\)");

    @Test
    public void testPlain() throws Exception {
        isolated("plain");
    }

    @Test
    public void testApplicationSetsSlf4jProvider() throws Exception {
        isolated("provider-property", PROVIDER_PROPERTY);
    }

    /** The directory of one run, below the target directory. */
    protected Path newHome(String name) throws IOException {
        return AgentFork.newHome("slf4j-isolation", name, "zabbix = no\n");
    }

    /**
     * Starts the JVM with the jar under test. It runs {@link Slf4jIsolationApp}, or a class that calls it with the same
     * argument.
     *
     * @param jvmOptions those of the case and the Logback configuration
     * @param classpath  the application's classes and its own slf4j and Logback
     * @param marker     the argument of the application
     */
    protected AgentFork.Result start(Path home, List<String> jvmOptions, List<String> classpath, String marker)
            throws Exception {
        List<String> args = new ArrayList<String>(jvmOptions);
        args.add("-cp");
        args.add(String.join(File.pathSeparator, classpath));
        args.add(Slf4jIsolationApp.class.getName());
        args.add(marker);
        return AgentFork.run(home, args);
    }

    /** Fails if the agent's slf4j is not there: the run would otherwise pass without it. */
    protected void assertAgentSlf4j(Path home, AgentFork.Result r) throws IOException {
        assertTrue("agent did not start\n" + r.diag, r.output.contains("ZORKA agent starting at"));
    }

    /** What the agent's logger factory wrote in the run, empty if nothing. */
    protected String agentLog(Path home, AgentFork.Result r) throws IOException {
        Path log = home.resolve("log").resolve("zorka.log");
        return Files.isRegularFile(log) ? new String(Files.readAllBytes(log), StandardCharsets.UTF_8) : "";
    }

    private void isolated(String name, String... jvmOptions) throws Exception {
        String marker = "ISOLATION-MARKER-" + UUID.randomUUID();
        Path home = newHome(name);
        // a file of its own: run from the test jar, the resource is not a file
        Path config = home.resolve("slf4j-isolation-logback.xml");
        try (InputStream is = Slf4jIsolationIT.class.getResourceAsStream("/slf4j-isolation-logback.xml")) {
            assertNotNull("slf4j-isolation-logback.xml is not on the test classpath", is);
            Files.copy(is, config);
        }

        List<String> options = new ArrayList<String>(Arrays.asList(jvmOptions));
        options.add("-Dlogback.configurationFile=" + config);
        AgentFork.Result r = start(home, options, appClasspath(), marker);
        String diag = r.diag;

        assertTrue("JVM did not exit within 120 s\n" + diag, r.finished);
        assertEquals("exit code\n" + diag, 0, r.exitCode);
        assertTrue("the application's slf4j did not bind to Logback\n" + diag,
                r.output.contains("APP-LOGGER-FACTORY ch.qos.logback.classic.LoggerContext"));
        assertTrue("marked line is not in the application's Logback output\n" + diag,
                r.output.contains("APPLOG com.example.isolation.App " + marker));
        assertFalse("the application's line leaked into the agent log\n" + diag, agentLog(home, r).contains(marker));
        assertAgentSlf4j(home, r);
        assertFalse("agent logger in the application's Logback output\n" + diag,
                AGENT_LOGGER_IN_LOGBACK.matcher(r.output).find());
        assertFalse("slf4j status line in output\n" + diag, SLF4J_STATUS.matcher(r.output).find());
    }

    /** The application's classes and its own slf4j and Logback; no Zorka, so only the agent jar brings that. */
    private List<String> appClasspath() throws Exception {
        List<String> cp = new ArrayList<String>();
        cp.add(codeSource(Slf4jIsolationApp.class));
        for (String prop : new String[] {"slf4j.api.jar", "logback.classic.jar", "logback.core.jar"}) {
            String path = System.getProperty(prop);
            assertNotNull("system property " + prop + " is not set", path);
            assertTrue(prop + " not found: " + path, new File(path).isFile());
            cp.add(path);
        }
        return cp;
    }

    private static String codeSource(Class<?> type) throws Exception {
        return new File(type.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }
}
