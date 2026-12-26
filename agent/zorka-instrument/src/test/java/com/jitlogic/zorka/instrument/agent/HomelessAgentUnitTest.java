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
package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.common.ZorkaService;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.ext.ExtensionStatus;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import com.jitlogic.zorka.instrument.BuiltinModules;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import javax.management.MBeanServer;
import javax.management.ObjectName;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.Assert.*;

/**
 * The whole start of an agent without a home directory: what would lie below it either goes to the directory that is
 * set for it, or is left out with a message. Nothing falls back to the working directory.
 */
public class HomelessAgentUnitTest {

    /** A class that {@code spy.dump} matches; any class bytes do. */
    private static final String DUMPED = "com/jitlogic/zorka/instrument/agent/HomelessAgentUnitTest";

    /** What an agent could write into the user's home directory, where other programs write too. */
    private static final List<String> HOME_NAMES =
        Arrays.asList("log", "tuner", "dump", "ext", "zorka.log", "thread-dumps.log");

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private AgentInstance agent;
    private TestSpyRetransformer retransformer;
    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;
    private Set<ObjectName> zorkaMBeansBefore;
    private long configErrorsBefore;

    @Before
    public void setUp() throws Exception {
        trapper = new MemoryTrapper();
        // Not a MemoryTrapper itself: initLoggers() replaces that one when no log output is on.
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper::trap);
        trapper.drain();
        zorkaMBeansBefore = zorkaMBeans();
        configErrorsBefore = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
        SpyClassLookup.INSTANCE = new SpyClassLookup();
    }

    @After
    public void tearDown() throws Exception {
        try {
            if (agent != null) {
                agent.shutdown();
            }
        } finally {
            MBeanServer mbs = ManagementFactory.getPlatformMBeanServer();
            for (ObjectName on : zorkaMBeans()) {
                if (!zorkaMBeansBefore.contains(on)) {
                    mbs.unregisterMBean(on);
                }
            }
            ZorkaTrapper installed = ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
            if (installed instanceof ZorkaService) {
                ((ZorkaService) installed).shutdown();
            }
        }
    }

    private static Set<ObjectName> zorkaMBeans() throws Exception {
        return ManagementFactory.getPlatformMBeanServer().queryNames(new ObjectName("zorka:*"), null);
    }

    /** Everything that writes or reads below the home directory is switched on. */
    private static Properties everything() {
        Properties props = new Properties();
        // Self-contained: no port, one Module.
        props.setProperty("zabbix", "no");
        props.setProperty("modules", "jvm");
        props.setProperty("modules.auto", "no");
        props.setProperty("jvm.hiccup", "no");
        props.setProperty("jvm.thread.monitor", "yes");

        props.setProperty("spy.dump", DUMPED.replace('/', '.'));
        props.setProperty("tracer.tuner", "true");
        props.setProperty("extensions", "okext");
        props.setProperty("jvm.thread.dumper", "yes");
        props.setProperty("zorka.log.file", "yes");
        return props;
    }

    /** Starts the agent, then has the writers of the dump and of the tuner do their work. */
    private void startAndUse(Properties props) throws Exception {
        AgentConfig config = new AgentConfig(Collections.singletonList(ConfigLayer.of(props)), key -> "prop." + key);
        retransformer = new TestSpyRetransformer();
        agent = new AgentInstance(config, retransformer, Collections.singletonList(BuiltinModules.catalog()));
        agent.start();

        byte[] bytes;
        try (InputStream is = getClass().getResourceAsStream("/" + DUMPED + ".class")) {
            bytes = read(is);
        }
        agent.getClassTransformer().transform(getClass().getClassLoader(), DUMPED, null, null, bytes);
        agent.getTracerMatcherSet().add("test.myapp.SomeClass", "someMethod", "()V");
    }

    private static byte[] read(InputStream is) throws Exception {
        ByteArrayOutputStream os = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        for (int n = is.read(buf); n >= 0; n = is.read(buf)) {
            os.write(buf, 0, n);
        }
        return os.toByteArray();
    }

    private static void list(File dir, String path, Set<String> into) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File f : files) {
            String name = path + f.getName();
            if (!name.equals("target")) {
                into.add(name);
                if (f.isDirectory()) {
                    list(f, name + "/", into);
                }
            }
        }
    }

    private static Set<String> workingDirectory() {
        Set<String> rslt = new TreeSet<String>();
        list(new File("."), "", rslt);
        return rslt;
    }

    private static Set<String> userHome() {
        Set<String> rslt = new TreeSet<String>();
        for (String name : HOME_NAMES) {
            if (new File(System.getProperty("user.home"), name).exists()) {
                rslt.add(name);
            }
        }
        return rslt;
    }

    private List<String> errors() {
        List<String> rslt = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == ZorkaLogLevel.ERROR) {
                rslt.add(m.getMsg());
            }
        }
        return rslt;
    }

    private long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) - configErrorsBefore;
    }

    @Test
    public void withoutDirectoriesNothingIsWrittenAndEachSettingIsReportedOnce() throws Exception {
        Set<String> cwd = workingDirectory();
        Set<String> home = userHome();

        startAndUse(everything());

        List<String> errors = errors();
        Collections.sort(errors); // the order of the start is not what this is about
        assertEquals(Arrays.asList(
            "prop.extensions has no effect: there is no home directory. Set prop.zorka.ext.dir.",
            "prop.jvm.thread.dumper has no effect: there is no home directory. Set "
                + "prop.jvm.thread.dumper.log.path or prop.zorka.log.dir.",
            "prop.spy.dump has no effect: there is no home directory. Set prop.spy.dump.dir.",
            "prop.zorka.log.file has no effect: there is no home directory. Set prop.zorka.log.dir."), errors);
        assertEquals(4, configErrors());
        assertNotNull("the tuner runs, in memory", agent.getTracerTuner());
        assertEquals(cwd, workingDirectory());
        assertEquals(home, userHome());
    }

    /** An Extension jar made of the fixture {@code okext} of zorka-core. */
    private void extensionJar(File dir) throws Exception {
        String pkg = "com/jitlogic/zorka/core/test/ext/fixtures/okext/";
        Manifest mf = new Manifest();
        Attributes attrs = mf.getMainAttributes();
        attrs.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attrs.putValue("Zorka-Extension-Id", "okext");
        attrs.putValue("Zorka-Extension-Version", "1.0");
        attrs.putValue("Zorka-Extension-Catalog", pkg.replace('/', '.') + "OkCatalog");
        attrs.putValue("Zorka-Api-Version", "1.0");
        try (JarOutputStream jar = new JarOutputStream(new FileOutputStream(new File(dir, "okext.jar")), mf)) {
            for (String name : Arrays.asList("OkCatalog", "OkModule", "OkSecond", "OkSql")) {
                jar.putNextEntry(new JarEntry(pkg + name + ".class"));
                try (InputStream is = getClass().getResourceAsStream("/" + pkg + name + ".class")) {
                    jar.write(read(is));
                }
                jar.closeEntry();
            }
        }
    }

    @Test
    public void eachDirectorySettingIsUsed() throws Exception {
        File logs = new File(tmp.getRoot(), "logs");
        File dumps = new File(tmp.getRoot(), "dumps");
        File tuner = new File(tmp.getRoot(), "tuner");
        File ext = tmp.newFolder("extensions");
        extensionJar(ext);
        Properties props = everything();
        props.setProperty("zorka.log.dir", logs.getPath());
        props.setProperty("spy.dump.dir", dumps.getPath());
        props.setProperty("tracer.tuner.dir", tuner.getPath());
        props.setProperty("zorka.ext.dir", ext.getPath());
        Set<String> cwd = workingDirectory();
        Set<String> home = userHome();

        startAndUse(props);

        assertTrue(new File(logs, "zorka.log").isFile());
        assertTrue(new File(logs, "thread-dumps.log").isFile());
        assertTrue(new File(dumps, "in/" + DUMPED + ".class").isFile());
        assertTrue(new File(tuner, "_log.ztx").isFile());
        assertEquals(ExtensionStatus.LOADED, agent.getExtensionManager().extension("okext").status());
        assertEquals(0, configErrors());
        assertEquals(cwd, workingDirectory());
        assertEquals(home, userHome());
    }
}
