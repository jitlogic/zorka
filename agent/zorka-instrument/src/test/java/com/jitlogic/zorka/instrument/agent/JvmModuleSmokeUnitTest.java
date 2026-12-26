package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.AgentInstance;
import com.jitlogic.zorka.core.spy.SpyClassLookup;
import com.jitlogic.zorka.instrument.BuiltinModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.core.test.spy.support.TestSpyRetransformer;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;

import static org.junit.Assert.*;

/** Module {@code jvm} traces no HTTP client: {@code HttpURLConnection} is Module {@code http/jdk-client}. */
public class JvmModuleSmokeUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private InstrumentFixture fixture;
    private AgentInstance agent;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
        if (agent != null) {
            agent.shutdown();
        }
    }

    @Test
    public void jvmRegistersNoHttpClientProbeAndLoadsNoHttpModule() {
        fixture = InstrumentFixture.builder().tracer(true).dtrace(true).modules("jvm").start();

        assertFalse(fixture.sdefs().containsKey("SUN_HTTP_CLIENT_CONNECT"));
        for (String name : fixture.sdefs().keySet()) {
            assertFalse(name, name.startsWith("JDK_HUC") || name.startsWith("JDK_HTTP_CLIENT"));
        }
        assertFalse("jvm does not load http", fixture.createdModules().contains("http"));
        assertTrue(fixture.createdModules().contains("jvm"));
    }

    /** Starts an agent without a home directory, with Module {@code jvm}, its thread monitor and dumper. */
    private AgentInstance startWithoutHome(Map<String, String> literal, String... more) {
        Properties props = new Properties();
        for (int i = 0; i + 1 < more.length; i += 2) {
            props.setProperty(more[i], more[i + 1]);
        }
        props.setProperty("zabbix", "no");
        props.setProperty("modules", "jvm");
        props.setProperty("modules.auto", "no");
        props.setProperty("jvm.hiccup", "no");
        props.setProperty("jvm.thread.monitor", "yes");
        props.setProperty("jvm.thread.dumper", "yes");
        props.setProperty("zorka.log.file", "no");
        props.setProperty("tracer.tuner", "no");
        props.setProperty("zorka.diagnostics", "no");
        AgentConfig config = new AgentConfig(
            Arrays.asList(ConfigLayer.of(props), ConfigLayer.literal(literal)), key -> key);
        SpyClassLookup.INSTANCE = new SpyClassLookup();
        agent = new AgentInstance(config, new TestSpyRetransformer(),
            Collections.singletonList(BuiltinModules.catalog()));
        agent.start();
        return agent;
    }

    private static JvmModule jvm(AgentInstance agent) {
        return agent.getModuleManager().registry().get(JvmModule.class);
    }

    @Test
    public void dumperWithoutAnyDirectoryIsNotStartedButTheMonitorIs() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        AgentInstance agent = startWithoutHome(Collections.<String, String>emptyMap());

        assertNull(jvm(agent).dumperTask());
        assertNotNull(jvm(agent).monitorTask());
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    /** The log directory is empty and the path refers to it through another key: the file would land in {@code /}. */
    @Test
    public void dumperPathThatNeedsTheMissingLogDirectoryIndirectlyIsNotUsed() {
        long errors = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        AgentInstance agent = startWithoutHome(ZorkaUtil.map("zorka.log.dir", ""),
            "my.dir", "${&zorka.log.dir}", "jvm.thread.dumper.log.path", "${my.dir}/dumps-of-test.log");

        assertNull(jvm(agent).dumperTask());
        assertNotNull(jvm(agent).monitorTask());
        assertEquals(errors + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void dumperWritesBelowZorkaLogDir() {
        File dir = new File(tmp.getRoot(), "made");

        AgentInstance agent = startWithoutHome(ZorkaUtil.map("zorka.log.dir", dir.getPath()));

        assertNotNull(jvm(agent).dumperTask());
        assertTrue(new File(dir, "thread-dumps.log").isFile());
    }

    @Test
    public void literalDumperPathReachesTheFileTrapperUnchanged() {
        File log = new File(tmp.getRoot(), "${zorka.log.dir}-${x:y}.log");

        AgentInstance agent = startWithoutHome(ZorkaUtil.map("jvm.thread.dumper.log.path", log.getPath()));

        assertNotNull(jvm(agent).dumperTask());
        assertTrue(log.isFile());
    }
}
