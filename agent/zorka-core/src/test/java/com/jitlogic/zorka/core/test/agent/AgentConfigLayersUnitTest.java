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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.agent;

import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.*;

/** {@code AgentConfig} built from layers of properties, without a home directory. */
public class AgentConfigLayersUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Properties props(String... kv) {
        Properties props = new Properties();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        return props;
    }

    private static AgentConfig config(ConfigLayer... layers) {
        return new AgentConfig(Arrays.asList(layers), key -> key);
    }

    @Test
    public void laterLayerWinsOverEarlierAndBundledValue() {
        Map<String, String> literal = ZorkaUtil.map("zorka.req.threads", "7", "test.b", "literal");

        AgentConfig config = config(
                ConfigLayer.of(props("zorka.req.threads", "6", "zorka.req.queue", "65", "test.a", "first",
                        "test.b", "first")),
                ConfigLayer.literal(literal),
                ConfigLayer.of(props("test.a", "last")));

        assertEquals("7", config.get("zorka.req.threads"));   // later over earlier and bundled
        assertEquals("65", config.get("zorka.req.queue"));    // earlier over bundled
        assertEquals("last", config.get("test.a"));
        assertEquals("literal", config.get("test.b"));
        assertEquals("10000", config.get("zorka.req.timeout")); // bundled: in no layer
    }

    @Test
    public void layerIsACopyOfItsInput() {
        Properties defaults = props("test.defaulted", "yes");
        Properties input = new Properties(defaults);
        input.setProperty("test.a", "before");
        Map<String, String> literalInput = ZorkaUtil.map("test.b", "before", "test.c", null);
        ConfigLayer ordinary = ConfigLayer.of(input);
        ConfigLayer literal = ConfigLayer.literal(literalInput);

        input.setProperty("test.a", "after");
        literalInput.put("test.b", "after");

        AgentConfig config = config(ordinary, literal);

        assertEquals("before", config.get("test.a"));
        assertEquals("before", config.get("test.b"));
        assertEquals("yes", config.get("test.defaulted"));
        assertNull(config.get("test.c"));
    }

    @Test
    public void hasNoHomeDirectoryAndIgnoresHomeAndIncludeInLayers() throws Exception {
        File included = tmp.newFile("included.properties");
        Files.write(included.toPath(), "test.included = yes\n".getBytes(StandardCharsets.UTF_8));

        AgentConfig config = config(
                ConfigLayer.of(props("zorka.home.dir", tmp.getRoot().getPath(), "include", included.getPath())),
                ConfigLayer.literal(ZorkaUtil.map("zorka.home.dir", tmp.getRoot().getPath())));

        assertNull(config.getHomeDir());
        assertNull(config.get("zorka.home.dir"));
        assertNull(config.homeFile("tuner"));
        assertNull(config.get("zorka.log.dir"));
        assertNull(config.get("test.included"));
    }

    @Test
    public void reloadLeavesAllValues() {
        AgentConfig config = config(ConfigLayer.of(props("test.a", "layer")));
        config.setCfg("test.a", "set");
        config.setCfg("test.b", "set");
        Properties before = new Properties();
        before.putAll(config.getProperties());

        config.reload();

        assertEquals(before, config.getProperties());
    }

    /** The forms of the Agent's substitution and a backslash, each as written and as an ordinary value reads. */
    private static final String[][] FORMS = {
            // written, substituted
            {"${$ZORKA_TEST_ENV}", "from-env"},
            {"${@zorka.test.sys}", "from-sys"},
            {"${&test.target}", "from-cfg"},
            {"${test.missing:fallback}", "fallback"},
            {"a\\b\\${$ZORKA_TEST_ENV}", "a\\b\\from-env"},
    };

    /** Sets an environment variable as the configuration sees it, and a system property. */
    private static void substitutionSources(AgentConfig config) throws Exception {
        Field sysenv = ZorkaConfig.class.getDeclaredField("sysenv");
        sysenv.setAccessible(true);
        sysenv.set(config, ZorkaUtil.map("ZORKA_TEST_ENV", "from-env", "USER", "duke", "HOSTNAME", "box"));
        System.setProperty("zorka.test.sys", "from-sys");
    }

    private static Map<String, String> formProps() {
        Map<String, String> props = new LinkedHashMap<String, String>();
        props.put("test.target", "from-cfg");
        for (int i = 0; i < FORMS.length; i++) {
            props.put("test.form." + i, FORMS[i][0]);
        }
        return props;
    }

    private static void assertForms(AgentConfig config, int column) {
        Map<String, String> map = config.mapCfg("test.form");
        for (int i = 0; i < FORMS.length; i++) {
            String key = "test.form." + i, expected = FORMS[i][column];
            assertEquals(expected, config.get(key));
            assertEquals(expected, config.stringCfg(key, null));
            assertEquals(Arrays.asList(expected), config.listCfg(key));
            assertEquals(expected, map.get("" + i));
        }
    }

    @Test
    public void literalValuesComeBackAsWritten() throws Exception {
        AgentConfig config = config(ConfigLayer.literal(formProps()));
        substitutionSources(config);

        assertForms(config, 0);
    }

    @Test
    public void ordinaryLayerAndBundledValuesAreSubstituted() throws Exception {
        Properties props = new Properties();
        props.putAll(formProps());
        AgentConfig config = config(ConfigLayer.of(props));
        substitutionSources(config);

        assertForms(config, 1);
        assertEquals("duke.box", config.get("zorka.hostname")); // bundled: ${$USER}.${$HOSTNAME}
    }

    @Test
    public void lastLayerSaysWhetherAValueIsLiteral() throws Exception {
        AgentConfig config = config(
                ConfigLayer.literal(ZorkaUtil.map("test.a", "${test.x:1}", "test.b", "${test.x:2}")),
                ConfigLayer.of(props("test.a", "${test.x:3}", "test.c", "${test.x:4}")),
                ConfigLayer.literal(ZorkaUtil.map("test.c", "${test.x:5}")));

        assertFalse(config.isLiteral("test.a"));
        assertTrue(config.isLiteral("test.b"));
        assertTrue(config.isLiteral("test.c"));
        assertFalse(config.isLiteral("zorka.hostname"));
        assertEquals("3", config.get("test.a"));
        assertEquals("${test.x:2}", config.get("test.b"));
        assertEquals("${test.x:5}", config.get("test.c"));

        config.setCfg("test.b", "${test.x:6}");

        assertTrue(config.isLiteral("test.b"));
        assertEquals("${test.x:6}", config.get("test.b"));
    }

    @Test
    public void referenceToALiteralKeyGivesItsText() {
        AgentConfig config = config(
                ConfigLayer.literal(ZorkaUtil.map("test.literal", "${test.x:1}")),
                ConfigLayer.of(props("test.ref", "<${&test.literal}>")));

        assertEquals("<${test.x:1}>", config.get("test.ref"));
        assertEquals("${test.x:1}", config.get("&test.literal"));
    }

    /** Runs initLoggers() and takes its trapper away again; returns what was logged without a log file. */
    private static List<String> initLoggers(AgentConfig config) {
        MemoryTrapper trapper = new MemoryTrapper();
        // Not a MemoryTrapper itself: initLoggers() replaces that one when no log output is on.
        return initLoggers(config, trapper, trapper::trap);
    }

    /** The same with {@code before} as the trapper that initLoggers() finds; what {@code trapper} holds is returned. */
    private static List<String> initLoggers(AgentConfig config, MemoryTrapper trapper, ZorkaTrapper before) {
        ZorkaTrapper old = ZorkaLoggerFactory.getInstance().swapTrapper(before);
        trapper.drain();
        List<MemoryTrapper.TrapperMessage> logged;
        try {
            config.initLoggers();
        } finally {
            logged = trapper.drain(); // before the swap, which hands the held messages over
            ZorkaTrapper installed = ZorkaLoggerFactory.getInstance().swapTrapper(old);
            if (installed instanceof ZorkaService) {
                ((ZorkaService) installed).shutdown();
            }
        }
        List<String> rslt = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : logged) {
            if (m.getLogLevel() == ZorkaLogLevel.ERROR) {
                rslt.add(m.getMsg());
            }
        }
        return rslt;
    }

    @Test
    public void logFileWithoutHomeDirectoryNeedsZorkaLogDir() {
        for (AgentConfig config : Arrays.asList(config(), config(ConfigLayer.of(props("zorka.log.dir", " "))))) {
            long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

            assertNull(config.getLogDir());
            assertEquals(Collections.singletonList(
                    "zorka.log.file has no effect: there is no home directory. Set zorka.log.dir."),
                    initLoggers(config));
            assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        }
    }

    @Test
    public void logFileIsWrittenToZorkaLogDirWhichIsCreated() throws Exception {
        File dir = new File(tmp.getRoot(), "made/logs");

        AgentConfig config = config(ConfigLayer.literal(ZorkaUtil.map("zorka.log.dir", dir.getPath())));

        assertEquals(dir.getPath(), config.getLogDir());
        assertEquals(Collections.<String>emptyList(), initLoggers(config));
        assertTrue(new File(dir, "zorka.log").isFile());
    }

    /** Initializes loggers with a log directory that cannot be made (below a file); returns what went to the console. */
    private String consoleWithUnusableLogDir(File dir, String... kv) throws Exception {
        Properties props = props(kv);
        props.setProperty("zorka.log.file", "yes");
        props.setProperty("zorka.log.dir", dir.getPath());
        AgentConfig config = new AgentConfig(Collections.singletonList(ConfigLayer.of(props)), key -> "my." + key);
        PrintStream stdout = System.out;
        ByteArrayOutputStream console = new ByteArrayOutputStream();
        System.setOut(new PrintStream(console, true));
        // A MemoryTrapper as at the Agent start: the console gets what it holds.
        MemoryTrapper held = new MemoryTrapper();
        try {
            initLoggers(config, held, held);
        } finally {
            System.setOut(stdout);
        }
        return console.toString();
    }

    @Test
    public void logDirectoryThatCannotBeMadeIsReportedOnTheConsole() throws Exception {
        File dir = new File(tmp.newFile("file"), "logs");
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        String console = consoleWithUnusableLogDir(dir);

        assertTrue(console, console.contains("Cannot write to the log directory '" + dir.getPath()
                + "' (my.zorka.log.dir): there is no log file."));
        assertTrue("later messages go there too: " + console, console.contains("Starting ZORKA agent"));
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void logDirectoryThatCannotBeMadeLeavesTheOtherOutputsAlone() throws Exception {
        File dir = new File(tmp.newFile("file"), "logs");
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        assertEquals("", consoleWithUnusableLogDir(dir, "zorka.log.syslog", "yes", "zorka.hostname", "test"));
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void logFileOfAHomeDirectoryStaysThere() throws Exception {
        File home = tmp.newFolder("home");
        File other = tmp.newFolder("other");
        assertTrue(new File(home, "log").mkdir());
        Files.write(new File(home, "zorka.properties").toPath(),
                ("zorka.log.dir = " + other.getPath() + "\n").getBytes(StandardCharsets.UTF_8));
        AgentConfig config = new AgentConfig(home.getPath());

        initLoggers(config);

        assertEquals(new File(home, "log").getPath(), config.getLogDir());
        assertTrue(new File(home, "log/zorka.log").isFile());
        assertArrayEquals(new String[0], other.list());
    }
}
