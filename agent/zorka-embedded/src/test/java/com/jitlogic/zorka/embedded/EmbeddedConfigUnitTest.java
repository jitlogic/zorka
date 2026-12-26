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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.FileTrapper;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.LoggerFactory;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Supplier;

import static org.junit.Assert.*;

/** The configuration and the messages that the Embedded Agent makes of a start request. */
public class EmbeddedConfigUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final Map<String, String> NONE = Collections.emptyMap();

    private static final Supplier<String> NOT_ASKED = () -> {
        throw new AssertionError("the runtime name was asked for");
    };

    private static Map<String, String> map(String... kv) {
        return ZorkaUtil.map((Object[]) kv);
    }

    private static Map<String, Object> request(Map<String, String> properties, Map<String, String> environment,
                                               Map<String, String> defaults) {
        return ZorkaUtil.map(EmbeddedAgent.PROPERTIES, properties, EmbeddedAgent.ENVIRONMENT, environment,
                EmbeddedAgent.DEFAULTS, defaults);
    }

    private static EmbeddedConfig from(Map<String, Object> request) {
        return EmbeddedConfig.from(request, map("HOSTNAME", "box"), NOT_ASKED);
    }

    private static AgentConfig config(String... properties) {
        return from(request(map(properties), NONE, NONE)).config();
    }

    @Test
    public void emptyRequestGivesTheEmbeddedDefaults() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        EmbeddedConfig embedded = from(request(NONE, NONE, NONE));
        AgentConfig config = embedded.config();

        assertFalse(config.boolCfg("zabbix", true));
        assertFalse(config.boolCfg("zorka.log.file", true));
        assertTrue(config.boolCfg("zorka.log.console", false));
        assertEquals("WARN", config.get("log"));
        assertFalse(config.boolCfg("tracer", true));
        assertFalse(config.boolCfg("tracer.net", true));
        assertEquals(Long.valueOf(0), config.longCfg("tracer.min.trace.time", 1000L));
        assertFalse(config.boolCfg("tracer.tuner", true));
        assertEquals("box", config.get("zorka.hostname"));
        assertNull(config.get("agent.attrs.local.service"));
        assertEquals(Collections.emptyList(), embedded.messages());
        assertEquals(errors, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void emptyRequestOpensNothingAndUsesNoDirectory() {
        AgentConfig config = config();

        for (String off : Arrays.asList("prometheus", "prometheus.push", "influxdb", "opentsdb", "graphite",
                "zabbix.active", "tracer.zabbix", "tracer.output.zipkin", "zorka.http", "zorka.log.syslog")) {
            assertFalse(off, config.boolCfg(off, false));
        }
        assertTrue(config.boolCfg("zorka.diagnostics", false));
        assertNull(config.get("spy.dump"));
        assertNull(config.getHomeDir());
        assertNull(config.getLogDir());
        assertNull(config.get("tracer.tuner.dir"));
        assertNull(config.get("zorka.ext.dir"));
        assertNull(config.homeFile("tuner"));
    }

    @Test
    public void partsThatAreMissingCountAsEmptyAndOtherKeysAreIgnored() {
        Map<String, Object> request = ZorkaUtil.map(EmbeddedAgent.OWN_PATHS, Collections.singleton("/zico/**"),
                EmbeddedAgent.APPLICATION, "orders", EmbeddedAgent.PROTOCOL, 1);

        for (EmbeddedConfig embedded : Arrays.asList(from(Collections.<String, Object>emptyMap()), from(request))) {
            assertEquals("WARN", embedded.config().get("log"));
            assertEquals(Collections.emptyList(), embedded.messages());
        }
    }

    @Test
    public void theEnvironmentAndTheRuntimeNameOfTheJvmAreTheirSources() {
        AgentConfig config = EmbeddedConfig.from(request(NONE, NONE, NONE)).config();

        assertFalse(config.get("zorka.hostname").isEmpty());
    }

    @Test
    public void propertiesAndVariablesReachTheConfigurationWithTheirMessages() {
        EmbeddedConfig embedded = from(request(map("zorka.zabbix", "yes", "zorka.log", "LOUD"),
                map("ZORKA_TRACER_TYPE", "streaming", "ZORKA_REQ_THREADS", "3"), NONE));

        assertTrue(embedded.config().boolCfg("zabbix", false));
        assertEquals("3", embedded.config().get("zorka.req.threads"));
        assertEquals("WARN", embedded.config().get("log"));
        assertNull("the Local Tracer", embedded.config().get("tracer.type"));
        assertEquals(2, embedded.messages().size());
    }

    @Test
    public void anAddressTurnsTheExternalZicoOnAndADirectoryTheTuner() {
        AgentConfig config = config("zorka.tracer.net.http.url", "http://zico:8640",
                "zorka.tracer.tuner.dir", "/var/tuner");

        assertTrue(config.boolCfg("tracer.net", false));
        assertTrue(config.boolCfg("tracer.tuner", false));

        config = config("zorka.tracer.net.http.url", "http://zico:8640", "zorka.tracer.net", "false",
                "zorka.tracer.tuner.dir", "/var/tuner", "zorka.tracer.tuner", "false");

        assertFalse(config.boolCfg("tracer.net", true));
        assertFalse(config.boolCfg("tracer.tuner", true));

        config = config("zorka.tracer.net.http.url", " ", "zorka.tracer.tuner.dir", "");

        assertFalse(config.boolCfg("tracer.net", true));
        assertFalse(config.boolCfg("tracer.tuner", true));
    }

    private static String hostname(Map<String, String> sysenv, String runtimeName) {
        return EmbeddedConfig.from(request(NONE, NONE, NONE), sysenv, () -> runtimeName).config()
                .get("zorka.hostname");
    }

    @Test
    public void theHostNameComesFromTheEnvironmentElseFromTheRuntimeName() {
        assertEquals("box", hostname(map("HOSTNAME", "box"), "12@other"));
        assertEquals("other", hostname(NONE, "12@other"));
        assertEquals("other", hostname(map("HOSTNAME", ""), "12@other"));
        assertEquals("zorka", hostname(NONE, "12"));
        assertEquals("zorka", hostname(NONE, "12@"));
        assertEquals("orders-1", EmbeddedConfig.from(request(map("zorka.hostname", "orders-1"), NONE, NONE),
                NONE, NOT_ASKED).config().get("zorka.hostname"));
    }

    @Test
    public void theServiceNameOfTheCallerGivesWayToTheProperty() {
        Map<String, String> defaults = map("agent.attrs.local.service", "from-spring");

        assertEquals("from-spring",
                from(request(NONE, NONE, defaults)).config().get("agent.attrs.local.service"));
        assertEquals("own", from(request(map("zorka.agent.attrs.local.service", "own"), NONE, defaults)).config()
                .get("agent.attrs.local.service"));
    }

    @Test
    public void valuesReachTheAgentAsWritten() {
        AgentConfig config = from(request(map("zorka.agent.attrs.a", "${x}"), map("ZORKA_AGENT_ATTRS_B", "${$HOME}"),
                map("agent.attrs.c", "${zorka.version}"))).config();

        assertEquals("${x}", config.get("agent.attrs.a"));
        assertEquals("${$HOME}", config.get("agent.attrs.b"));
        assertEquals("${zorka.version}", config.get("agent.attrs.c"));
        assertEquals(map("a", "${x}", "b", "${$HOME}", "c", "${zorka.version}"), config.mapCfg("agent.attrs"));
    }

    /** The errors that reading an int logs. */
    private static List<String> intErrors(ZorkaConfig config, String key) {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper old = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
        List<String> errors = new ArrayList<String>();
        try {
            assertEquals(Integer.valueOf(7), config.intCfg(key, 7));
        } finally {
            for (MemoryTrapper.TrapperMessage m : trapper.drain()) {
                errors.add(m.getMsg());
            }
            ZorkaLoggerFactory.getInstance().swapTrapper(old);
        }
        return errors;
    }

    @Test
    public void anUnreadableNumberIsReportedWithTheNameTheUserWrote() {
        String key = "tracer.max.trace.records";

        assertEquals(Collections.singletonList("Cannot parse key 'zorka.tracer.max.trace.records' -> 'many'. "
                        + "Returning default value of 7."),
                intErrors(config("zorka.tracer.max.trace.records", "many"), key));
        assertEquals(Collections.singletonList("Cannot parse key 'ZORKA_TRACER_MAX_TRACE_RECORDS' -> 'many'. "
                        + "Returning default value of 7."),
                intErrors(from(request(NONE, map("ZORKA_TRACER_MAX_TRACE_RECORDS", "many"), NONE)).config(), key));
    }

    private static boolean console(String... properties) {
        return config(properties).boolCfg("zorka.log.console", false);
    }

    @Test
    public void theConsoleGivesWayToTheSyslogAndToALogFile() {
        for (String on : Arrays.asList("true", "yes", " YES ", "True")) {
            assertFalse(on, console("zorka.log.syslog", on));
            assertFalse(on, console("zorka.log.file", on, "zorka.log.dir", "/var/log/x"));
        }
        assertTrue(console("zorka.log.syslog", "no"));
        assertTrue("unreadable counts as off", console("zorka.log.syslog", "on"));
        assertTrue("there is no file", console("zorka.log.file", "true"));
        assertTrue("there is no file", console("zorka.log.file", "true", "zorka.log.dir", " "));
        assertTrue(console("zorka.log.dir", "/var/log/x"));

        assertTrue(console("zorka.log.console", "true", "zorka.log.syslog", "true"));
        assertTrue(console("zorka.log.console", "true", "zorka.log.file", "true", "zorka.log.dir", "/var/log/x"));
    }

    @Test
    public void theLoggerSetupTakesTheLevelsOfAConfiguration() {
        AgentConfig config = config("zorka.log", "LOUD", "zorka.log.com.a", "FATAL", "zorka.log.com.b", "4m",
                "zorka.log.com.c", "", "zorka.log.level", "nope", "zorka.log.size", "4m", "zorka.log.com.d", "debug");
        try {
            ZorkaLoggerFactory.getInstance().configure(config.getProperties());
        } finally {
            ZorkaLoggerFactory.getInstance().configure(new Properties());
        }
    }

    /**
     * Runs initLoggers(), writes one line and takes the trapper away again.
     *
     * @return what went to the console
     */
    private static String logOneLine(AgentConfig config) {
        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper old = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
        PrintStream stdout = System.out;
        ByteArrayOutputStream console = new ByteArrayOutputStream();
        System.setOut(new PrintStream(console, true));
        try {
            config.initLoggers();
            LoggerFactory.getLogger(EmbeddedConfigUnitTest.class).warn("a line of the test");
        } finally {
            System.setOut(stdout);
            ZorkaTrapper installed = ZorkaLoggerFactory.getInstance().swapTrapper(old);
            if (installed instanceof FileTrapper) {
                ((FileTrapper) installed).drain(5000);
                ((FileTrapper) installed).shutdown();
            }
            ZorkaLoggerFactory.getInstance().configure(new Properties());
        }
        return console.toString();
    }

    private static int count(String text, String part) {
        int count = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
            count++;
        }
        return count;
    }

    @Test
    public void aLogFileWithItsDirectoryGetsTheLog() throws Exception {
        File dir = new File(tmp.getRoot(), "logs");

        String console = logOneLine(config("zorka.log.file", "true", "zorka.log.dir", dir.getPath()));

        String file = new String(Files.readAllBytes(new File(dir, "zorka.log").toPath()), StandardCharsets.UTF_8);
        assertTrue(file, file.contains("a line of the test"));
        assertEquals("", console);
    }

    @Test
    public void aLogFileWithoutADirectoryLeavesTheLogOnTheConsole() {
        String console = logOneLine(config("zorka.log.file", "true"));

        assertEquals(console, 1, count(console, "a line of the test"));
        assertEquals(console, 1, count(console, "zorka.log.dir"));
    }

    @Test
    public void embeddedPropertiesHoldOnlyWhatDiffersFromTheBundledFile() {
        Properties bundled = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
        Properties embedded = ZorkaConfig.defaultProperties(EmbeddedConfig.EMBEDDED_PROPERTIES);

        assertFalse(embedded.isEmpty());
        assertNull("decided at the start", embedded.getProperty("tracer"));
        for (String key : embedded.stringPropertyNames()) {
            assertNotEquals(key, bundled.getProperty(key), embedded.getProperty(key));
        }
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    /** A key with a boolean or a number as embedded default. */
    private static final class Checked {
        final String property, variable, key;
        /** The default in the code of the Module that reads the key: it is the Standalone Agent's. */
        final Object coded;
        final Object embedded;

        Checked(String property, String variable, String key, Object coded, Object embedded) {
            this.property = property;
            this.variable = variable;
            this.key = key;
            this.coded = coded;
            this.embedded = embedded;
        }

        /** @return the value as the Module that reads the key sees it */
        Object read(AgentConfig config) {
            return coded instanceof Long ? config.longCfg(key, (Long) coded) : config.boolCfg(key, (Boolean) coded);
        }

        String expected() {
            return coded instanceof Long ? "Use a whole number." : "Use true or false.";
        }
    }

    private static final Checked[] CHECKED = {
            new Checked("zorka.zabbix", "ZORKA_ZABBIX", "zabbix", true, false),
            new Checked("zorka.log.file", "ZORKA_LOG_FILE", "zorka.log.file", true, false),
            new Checked("zorka.log.console", "ZORKA_LOG_CONSOLE", "zorka.log.console", false, true),
            new Checked("zorka.tracer.net", "ZORKA_TRACER_NET", "tracer.net", true, false),
            new Checked("zorka.tracer.min.trace.time", "ZORKA_TRACER_MIN_TRACE_TIME", "tracer.min.trace.time",
                    1000L, 0L),
            new Checked("zorka.tracer.tuner", "ZORKA_TRACER_TUNER", "tracer.tuner", true, false),
    };

    @Test
    public void everyEmbeddedDefaultHasItsCheck() {
        Set<String> keys = new HashSet<String>();
        keys.add("log");    // a log level: see KeyMappingUnitTest
        for (Checked c : CHECKED) {
            keys.add(c.key);
        }

        assertEquals("a new embedded default needs a row in CHECKED",
                ZorkaConfig.defaultProperties(EmbeddedConfig.EMBEDDED_PROPERTIES).stringPropertyNames(), keys);
    }

    @Test
    public void anUnreadableValueKeepsTheEmbeddedDefault() {
        for (Checked c : CHECKED) {
            for (String value : Arrays.asList("maybe", "", "  ")) {
                for (String name : Arrays.asList(c.property, c.variable)) {
                    String at = name + "=" + value;
                    long errors = configErrors();

                    EmbeddedConfig embedded = from(name.equals(c.property)
                            ? request(map(name, value), NONE, NONE) : request(NONE, map(name, value), NONE));

                    assertEquals(at, c.embedded, c.read(embedded.config()));
                    assertEquals(at, c.embedded, c.read(embedded.config()));
                    assertEquals(Collections.singletonList(name + " has no valid value: "
                            + (value.trim().isEmpty() ? "(empty)" : value) + ". " + c.expected()
                            + " The setting is ignored."), embedded.messages());
                    assertEquals(at, errors + 1, configErrors());
                }
            }
        }
    }

    @Test
    public void readableValuesAreTaken() {
        for (Checked c : CHECKED) {
            boolean number = c.coded instanceof Long;
            for (String value : number ? Arrays.asList(" 250 ", "-1") : Arrays.asList("true", "YES", " no ", "False")) {
                String at = c.property + "=" + value;
                long errors = configErrors();

                EmbeddedConfig embedded = from(request(map(c.property, value), NONE, NONE));

                Object expected = number ? (Object) Long.valueOf(value.trim())
                        : (Object) ZorkaConfig.boolValue(value);
                assertEquals(at, expected, c.read(embedded.config()));
                assertEquals(at, value, embedded.config().get(c.key));
                assertEquals(at, Collections.emptyList(), embedded.messages());
                assertEquals(at, errors, configErrors());
            }
        }
    }

    @Test
    public void anUnreadableValueKeepsTheComputedDefault() {
        assertTrue(config("zorka.tracer.net", "maybe", "zorka.tracer.net.http.url", "http://zico:8640")
                .boolCfg("tracer.net", false));
        assertTrue(config("zorka.tracer.tuner", "maybe", "zorka.tracer.tuner.dir", "/var/tuner")
                .boolCfg("tracer.tuner", false));
        assertFalse(console("zorka.log.console", "maybe", "zorka.log.syslog", "true"));
    }

    @Test
    public void anUnreadablePropertyIsNotReplacedByTheVariable() {
        EmbeddedConfig embedded = from(request(map("zorka.zabbix", "maybe"), map("ZORKA_ZABBIX", "yes"), NONE));

        assertFalse(embedded.config().boolCfg("zabbix", true));
        assertEquals(1, embedded.messages().size());
    }

    @Test
    public void keysWithoutAnEmbeddedDefaultAreNotCheckedWhileMapping() {
        long errors = configErrors();

        EmbeddedConfig embedded = from(request(map("zorka.tracer", "maybe", "zorka.log.syslog", "maybe"), NONE, NONE));

        assertEquals("maybe", embedded.config().get("tracer"));
        assertEquals("maybe", embedded.config().get("zorka.log.syslog"));
        assertEquals(Collections.emptyList(), embedded.messages());
        assertEquals(errors, configErrors());
    }
}
