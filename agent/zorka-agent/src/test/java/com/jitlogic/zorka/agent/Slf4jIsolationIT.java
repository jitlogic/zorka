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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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

    private void isolated(String name, String... jvmOptions) throws Exception {
        String marker = "ISOLATION-MARKER-" + UUID.randomUUID();
        Path home = AgentFork.newHome("slf4j-isolation", name, "zabbix = no\n");
        File config = new File(Slf4jIsolationIT.class.getResource("/slf4j-isolation-logback.xml").toURI());

        List<String> args = new ArrayList<String>();
        for (String o : jvmOptions) {
            args.add(o);
        }
        args.add("-Dlogback.configurationFile=" + config);
        args.add("-cp");
        args.add(appClasspath());
        args.add(Slf4jIsolationApp.class.getName());
        args.add(marker);
        AgentFork.Result r = AgentFork.run(home, args);
        String diag = r.diag;

        assertTrue("JVM did not exit within 120 s\n" + diag, r.finished);
        assertEquals("exit code\n" + diag, 0, r.exitCode);
        assertTrue("the application's slf4j did not bind to Logback\n" + diag,
                r.output.contains("APP-LOGGER-FACTORY ch.qos.logback.classic.LoggerContext"));
        assertTrue("marked line is not in the application's Logback output\n" + diag,
                r.output.contains("APPLOG com.example.isolation.App " + marker));
        Path agentLog = home.resolve("log").resolve("zorka.log");
        String agentLogText = Files.isRegularFile(agentLog)
                ? new String(Files.readAllBytes(agentLog), StandardCharsets.UTF_8) : "";
        assertFalse("the application's line leaked into the agent log\n" + diag, agentLogText.contains(marker));
        assertTrue("agent did not start\n" + diag, r.output.contains("ZORKA agent starting at"));
        assertFalse("agent logger in the application's Logback output\n" + diag,
                AGENT_LOGGER_IN_LOGBACK.matcher(r.output).find());
        assertFalse("slf4j status line in output\n" + diag, SLF4J_STATUS.matcher(r.output).find());
    }

    /** The application's classes and its own slf4j and Logback; no Zorka, so only the agent jar brings that. */
    private static String appClasspath() throws Exception {
        File appClasses = new File(Slf4jIsolationApp.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> cp = new ArrayList<String>();
        cp.add(appClasses.getPath());
        for (String prop : new String[] {"slf4j.api.jar", "logback.classic.jar", "logback.core.jar"}) {
            String path = System.getProperty(prop);
            assertNotNull("system property " + prop + " is not set", path);
            assertTrue(prop + " not found: " + path, new File(path).isFile());
            cp.add(path);
        }
        return String.join(File.pathSeparator, cp);
    }
}
