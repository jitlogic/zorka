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

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.LegacyConfig;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.core.test.support.TestModules;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaTrapper;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import static com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture.TPROBE1;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static org.junit.Assert.*;

/**
 * Configuration of removed features (scripts, the {@code zorka.https} server): each case is warned about once, at
 * start and at each restart, and nothing is loaded or started from it; none counts as a configuration error.
 */
public class LegacyConfigUnitTest extends ZorkaFixture {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;
    private long configErrors0;
    private final List<AgentInstance> agents = new ArrayList<AgentInstance>();

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(TestModules.CATALOG);
    }

    @Before
    public void setUp() {
        trapper = new MemoryTrapper();
        // Not a MemoryTrapper itself: initLoggers() replaces that one when no log output is on.
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper::trap);
        trapper.drain();
        configErrors0 = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @After
    public void tearDown() {
        for (AgentInstance a : agents) {
            a.shutdown();
        }
        trapper.drain();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    /** Starts a fresh agent on the fixture's properties plus the given ones; its home is a new temp dir. */
    private AgentInstance start(String... kv) throws Exception {
        Properties props = new Properties();
        props.putAll(configProperties);
        props.setProperty("zorka.home.dir", tmp.getRoot().getPath());
        props.setProperty("zabbix", "no");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            props.setProperty(kv[i], kv[i + 1]);
        }
        AgentInstance a = new AgentInstance(new AgentConfig(props), new TestSpyRetransformer(), catalogs());
        agents.add(a);
        a.start();
        return a;
    }

    private List<String> warnings(String text) {
        List<String> rslt = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == ZorkaLogLevel.WARN && m.getMsg() != null && m.getMsg().contains(text)) {
                rslt.add(m.getMsg());
            }
        }
        return rslt;
    }

    private void assertOneWarning(String text) {
        assertEquals(trapper.getAll().toString(), 1, warnings(text).size());
    }

    private long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - configErrors0;
    }

    @Test
    public void currentConfigurationIsNotWarnedAbout() throws Exception {
        start("zorka.http", "no", "zorka.http.tls", "yes", "zorka.http.keystore", "keystore.jks");
        assertEquals(Collections.<String>emptyList(), warnings("ignored"));
        assertEquals(Collections.<String>emptyList(), warnings("not loaded"));
    }

    @Test
    public void scriptsKeyIsWarnedAboutOnce() throws Exception {
        start("scripts", "init.bsh, jvm.bsh");
        assertOneWarning("'scripts'");
        assertTrue(warnings("'scripts'").get(0).contains("'modules'"));
        assertEquals(0, configErrors());
    }

    @Test
    public void emptyScriptsKeyIsWarnedAboutToo() throws Exception {
        start("scripts", "");
        assertOneWarning("'scripts'");
    }

    @Test
    public void scriptsAutoKeyIsWarnedAboutOnce() throws Exception {
        start("scripts.auto", "yes");
        assertOneWarning("'scripts.auto'");
        assertTrue(warnings("'scripts.auto'").get(0).contains("'modules.auto'"));
        assertEquals(0, configErrors());
    }

    @Test
    public void scriptRuleIsWarnedAboutAndCreatesNoModule() throws Exception {
        AgentInstance a = start("modules", "", "auto." + TestModules.PROBE_PREFIX, "test.bsh",
            "auto.com.example", "other.bsh");
        assertOneWarning("'auto." + TestModules.PROBE_PREFIX + " = test.bsh'");
        assertOneWarning("'auto.com.example = other.bsh'");
        assertEquals(0, configErrors());

        instantiate(a.getClassTransformer(), TPROBE1);
        // The catalog trigger of 'test' covers the same prefix: the script rule neither replaces nor adds to it.
        assertEquals(Collections.singletonList("test"), a.getModuleManager().registry().ids());
    }

    @Test
    public void scriptsDirKeyIsWarnedAboutOnce() throws Exception {
        start("zorka.scripts.dir", tmp.newFolder("myscripts").getPath());
        assertOneWarning("'zorka.scripts.dir'");
        assertEquals(0, configErrors());
    }

    @Test
    public void scriptFilesInHomeAreCountedAndNotLoaded() throws Exception {
        File scripts = tmp.newFolder("scripts");
        assertTrue(new File(scripts, "init.bsh").createNewFile());
        assertTrue(new File(scripts, "jdbc").mkdir());
        assertTrue(new File(scripts, "jdbc/pgsql.bsh").createNewFile());
        assertTrue(new File(scripts, "README.txt").createNewFile());

        AgentInstance a = start();

        assertOneWarning(scripts.getPath());
        assertTrue(warnings(scripts.getPath()).get(0), warnings(scripts.getPath()).get(0).contains(" 2 "));
        assertEquals(0, configErrors());
        assertEquals(Collections.<String>emptyList(), a.getModuleManager().registry().ids());
    }

    @Test
    public void scriptFilesInScriptsDirAreCountedInsteadOfHome() throws Exception {
        File dir = tmp.newFolder("myscripts");
        assertTrue(new File(dir, "a.bsh").createNewFile());
        File home = tmp.newFolder("scripts");
        assertTrue(new File(home, "b.bsh").createNewFile());

        start("zorka.scripts.dir", dir.getPath());

        assertOneWarning(dir.getPath());
        assertTrue(warnings(home.getPath() + " ").isEmpty());
    }

    @Test
    public void httpsKeysAreWarnedAboutOnceWithoutTheirValues() throws Exception {
        start("zorka.https", "yes", "zorka.https.port", "8643", "zorka.https.keystore.pass", "s3cr3t-pass");

        assertOneWarning("'zorka.https'");
        String warning = warnings("'zorka.https'").get(0);
        assertEquals(warning, 1, warnings("zorka.https").size());
        assertTrue(warning, warning.contains("'zorka.https.keystore.pass'"));
        assertTrue(warning, warning.contains("'zorka.https.port'"));
        // zorka.http is off by default: with TLS alone no port opens.
        assertTrue(warning, warning.contains("'zorka.http = yes'"));
        assertTrue(warning, warning.contains("'zorka.http.tls = yes'"));
        assertTrue(warning, warning.contains("'zorka.http.keystore'"));
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == ZorkaLogLevel.WARN) {
                assertFalse(m.getMsg(), m.getMsg().contains("s3cr3t-pass"));
            }
        }
        assertEquals(0, configErrors());
    }

    @Test
    public void anyHttpsKeyAloneIsWarnedAbout() throws Exception {
        start("zorka.https.addr", "127.0.0.1");
        assertOneWarning("'zorka.https.addr'");
        assertTrue(warnings("'zorka.https.addr'").get(0).contains("'zorka.http.tls = yes'"));
    }

    @Test
    public void restartWarnsAgainAboutHttpsKeys() throws Exception {
        AgentInstance a = start("zorka.https", "no");
        trapper.drain();

        a.restart();

        assertOneWarning("'zorka.https'");
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void restartWarnsAgainOnceAndCountsNoError() throws Exception {
        AgentInstance a = start("scripts", "init.bsh");
        trapper.drain();

        a.restart();

        assertOneWarning("'scripts'");
        // A restart starts counting anew; an old configuration is no error ("OK" to zorka.reload).
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void textsWithoutNames() throws Exception {
        File scripts = tmp.newFolder("scripts");
        assertTrue(new File(scripts, "init.bsh").createNewFile());
        Properties props = new Properties();
        props.setProperty("zorka.home.dir", tmp.getRoot().getPath());
        props.setProperty("scripts", "init.bsh");
        props.setProperty("scripts.auto", "yes");
        props.setProperty("auto.com.example", "other.bsh");
        props.setProperty("zorka.scripts.dir", scripts.getPath());
        props.setProperty("zorka.https", "yes");
        props.setProperty("zorka.https.port", "8643");

        LegacyConfig.warn(new AgentConfig(props));

        assertEquals(Arrays.asList(
                "Configuration key 'scripts' is ignored: BeanShell scripts are no longer supported, use 'modules'.",
                "Configuration key 'scripts.auto' is ignored, use 'modules.auto'.",
                "Rule 'auto.com.example = other.bsh' is ignored: BeanShell scripts are no longer supported, name a "
                        + "module id.",
                "Configuration key 'zorka.scripts.dir' is ignored: BeanShell scripts are no longer supported.",
                "Directory " + scripts.getPath() + " has 1 BeanShell script(s) (*.bsh): they are not loaded, "
                        + "BeanShell scripts are no longer supported.",
                "Configuration of the removed HTTPS server is ignored ('zorka.https', 'zorka.https.port'): for TLS "
                        + "on the built-in HTTP server set 'zorka.http = yes' and 'zorka.http.tls = yes' with "
                        + "'zorka.http.keystore' and 'zorka.http.keystore.pass'."),
                warnings(""));
    }

    @Test
    public void scriptFilesAreNotLookedAtWithoutAHomeDirectory() throws Exception {
        File dir = tmp.newFolder("myscripts");
        assertTrue(new File(dir, "a.bsh").createNewFile());
        Properties props = new Properties();
        props.setProperty("zorka.scripts.dir", dir.getPath());

        LegacyConfig.warn(new AgentConfig(props));

        assertEquals(Collections.singletonList(
                "Configuration key 'zorka.scripts.dir' is ignored: BeanShell scripts are no longer supported."),
                warnings(""));
    }
}
