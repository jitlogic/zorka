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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

/**
 * The packaged agent jar starts a JVM ({@code -javaagent}, {@code -version}) with no agent error or stack trace in
 * its output and log, and opens the JDK packages of the HTTP client Probes (the JVM of the build is Java 9+).
 */
public class AgentPremainSmokeIT {

    private static final Pattern TRACE = Pattern.compile(
            "(?m)^\\s+at \\S+\\(|Exception in thread|Caused by:|FATAL ERROR|^[\\w$.]+(Exception|Error)(:|$)");

    /** Lines are {@code <date> <time> <level> <tag> <message>}. */
    private static final Pattern LOG_ERROR = Pattern.compile("(?m)^\\S+ \\S+ (ERROR|FATAL) ");

    @Test
    public void testOnlyZabbixOff() throws Exception {
        smoke("zabbix", "zabbix = no\n");
    }

    @Test
    public void testModulesAndTracer() throws Exception {
        smoke("modules-tracer", "zabbix = no\nmodules = apache/tomcat\ntracer = yes\n");
    }

    @Test
    public void testSpyOff() throws Exception {
        start("spy-off", "zabbix = no\nspy = no\n");
    }

    private void smoke(String name, String properties) throws Exception {
        AgentFork.Result r = start(name, properties);

        assertTrue("java.net opened\n" + r.diag, r.output.contains("ZORKA: opened java.base/java.net to the agent"));
        assertTrue("jdk.internal.net.http opened\n" + r.diag,
            r.output.contains("ZORKA: opened java.net.http/jdk.internal.net.http to the agent"));
    }

    private AgentFork.Result start(String name, String properties) throws Exception {
        Path home = AgentFork.newHome("premain-smoke", name, properties);

        AgentFork.Result r = AgentFork.run(home, Collections.singletonList("-version"));
        String diag = r.diag;

        assertTrue("JVM did not exit within 120 s\n" + diag, r.finished);
        assertEquals("exit code\n" + diag, 0, r.exitCode);
        assertTrue("agent did not start\n" + diag, r.output.contains("ZORKA agent starting at"));
        for (String line : r.output.split("\\r?\\n")) {
            assertFalse("agent error line: " + line + "\n" + diag, line.startsWith("ERROR:"));
        }
        assertFalse("stack trace in output\n" + diag, TRACE.matcher(r.output).find());
        String log = new String(Files.readAllBytes(home.resolve("log").resolve("zorka.log")), StandardCharsets.UTF_8);
        assertTrue("agent log has no start\n" + diag, log.contains("Starting ZORKA agent"));
        assertFalse("stack trace in the agent log\n" + log, TRACE.matcher(log).find());
        assertFalse("error in the agent log\n" + log, LOG_ERROR.matcher(log).find());
        return r;
    }
}
