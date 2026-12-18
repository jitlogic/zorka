package com.jitlogic.zorka.core.test.ext;

import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.ZorkaControl;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionClassLoader;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.ext.ExtensionStatus;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.test.ext.support.TestExtJar;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.management.MBeanServer;
import javax.management.MBeanServerFactory;
import javax.management.ObjectName;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.Assert.*;

/** Extensions across {@code AgentInstance.reload()} (each reload sleeps 1 s) and their diagnostics. */
public class ExtensionReloadUnitTest extends ZorkaFixture {

    private final File extDir;
    private ExecutorService main;

    public ExtensionReloadUnitTest() throws IOException {
        extDir = Files.createTempDirectory("zorka-ext").toFile();
        TestExtJar.extension(extDir, "okext.jar", "okext", "okext", "OkCatalog");
        TestExtJar.extension(extDir, "nsext.jar", "nsext", "nsext", "NsCatalog");
        configProperties.setProperty("zorka.ext.dir", extDir.getPath());
        configProperties.setProperty("extensions", "okext");
        configProperties.setProperty("ext.error.limit", "3");
        configProperties.setProperty("modules", "okext/main");
        configProperties.setProperty("zabbix", "no");
    }

    @Before
    public void setUp() {
        AgentDiagnostics.clear(AgentDiagnostics.EXT_ERRORS);
        main = Executors.newSingleThreadExecutor();
    }

    @After
    public void tearDown() throws IOException {
        main.shutdownNow();
        if (mBeanServerRegistry.lookup("java") != null) {
            mBeanServerRegistry.unregister("java");
        }
        ZorkaUtil.rmrf(extDir);
    }

    private ExtensionManager extensions() {
        return agentInstance.getExtensionManager();
    }

    private ModuleRegistry registry() {
        return agentInstance.getModuleManager().registry();
    }

    private Map<String, Object> run(Object... kv) {
        Map<String, Object> rec = new HashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            rec.put((String) kv[i], kv[i + 1]);
        }
        for (SpyProcessor p : spyTransformer.getSdef("okext.sdef").getProcessors(Spy.ON_ENTER)) {
            rec = p.process(rec);
        }
        return rec;
    }

    private Object zabbix(String request) {
        final Object[] rslt = new Object[1];
        new ZabbixKeyDispatcher(agentInstance.getZabbixKeyRegistry(), null, Runnable::run, main, 5000, null)
                .dispatch(request, new ZorkaCallback() {
                    @Override
                    public void handleResult(Object r) {
                        rslt[0] = r;
                    }

                    @Override
                    public void handleError(Throwable e) {
                        rslt[0] = e;
                    }
                });
        return rslt[0];
    }

    @Test
    public void reloadResetsTripAndCounters() throws Exception {
        Extension ok = extensions().extension("okext");
        for (int i = 0; i < 3; i++) {
            run("THROW", true);
        }
        assertTrue(ok.awaitStop(5000));
        assertEquals(ExtensionStatus.TRIPPED, ok.status());
        String json = (String) zabbix("zorka.extensions[]");
        assertTrue(json, json.contains("\"status\":\"tripped\""));
        assertTrue(json, json.contains("\"errors\":3"));
        assertEquals(3, AgentDiagnostics.get(AgentDiagnostics.EXT_ERRORS));

        agentInstance.reload();

        assertEquals(ExtensionStatus.LOADED, ok.status());
        assertEquals(0, ok.errors());
        assertEquals("[{\"id\":\"okext\",\"version\":\"1.2.3\",\"status\":\"loaded\",\"errors\":0,\"configErrors\":0}]",
                zabbix("zorka.extensions[]"));
        assertEquals(1L, run().get("OKEXT"));
        assertEquals("EXT_ERRORS is not reset", 3, AgentDiagnostics.get(AgentDiagnostics.EXT_ERRORS));
    }

    @Test
    public void reloadLoadsNewIdsDisablesRemovedOnesAndReusesLoaders() throws Exception {
        Extension ok = extensions().extension("okext");
        ExtensionClassLoader loader = ok.classLoader();
        assertNull(extensions().extension("nsext"));

        configProperties.setProperty("extensions", "nsext, late");
        configProperties.setProperty("modules", "nsext/a");
        agentInstance.reload();

        assertEquals(ExtensionStatus.REFUSED, extensions().extension("late").status());

        assertEquals(ExtensionStatus.LOADED, extensions().extension("nsext").status());
        assertNotNull(registry().get("nsext/a"));
        assertEquals(ExtensionStatus.DISABLED, ok.status());
        assertEquals("not in extensions", ok.reason());
        assertNull("catalog withheld", registry().entry("okext/main"));
        assertNull(agentInstance.getZabbixKeyRegistry().lookup("okext.calls"));

        TestExtJar.extension(extDir, "late.jar", "okext", "late", "OkCatalog");
        configProperties.setProperty("extensions", "okext, nsext, late");
        configProperties.setProperty("modules", "okext/main");
        agentInstance.reload();

        assertEquals("refused ids are retried", ExtensionStatus.LOADED, extensions().extension("late").status());

        assertEquals(ExtensionStatus.LOADED, ok.status());
        assertSame("loader reused", loader, ok.classLoader());
        assertSame(loader, registry().get("okext/main").getClass().getClassLoader());
        assertEquals(0L, zabbix("okext.calls[]"));
    }

    @Test
    public void limitZeroNeverTrips() throws Exception {
        configProperties.setProperty("ext.error.limit", "0");
        agentInstance.reload();
        for (int i = 0; i < 10; i++) {
            run("THROW", true);
        }
        assertEquals(10, extensions().extension("okext").errors());
        assertEquals(ExtensionStatus.LOADED, extensions().extension("okext").status());
    }

    @Test
    public void diagnosticsShowRefusedExtensionsAndExtErrors() throws Exception {
        configProperties.setProperty("extensions", "okext, nosuch");
        extensions().start();

        String expected = "[{\"id\":\"okext\",\"version\":\"1.2.3\",\"status\":\"loaded\",\"errors\":0,"
                + "\"configErrors\":0},{\"id\":\"nosuch\",\"status\":\"refused\",\"errors\":0,\"configErrors\":1,"
                + "\"reason\":\"no jar with Zorka-Extension-Id nosuch\"}]";
        assertEquals(expected, zabbix("zorka.extensions[]"));
        ZorkaControl control = new ZorkaControl("java", "zorka:type=ZorkaControl", agentInstance);
        assertEquals(expected, control.getExtensions());

        assertEquals("ExtErrors", AgentDiagnostics.getName(AgentDiagnostics.EXT_ERRORS));
        assertEquals(41, AgentDiagnostics.EXT_ERRORS);
        run("THROW", true);
        // The diagnostics MBean waits (deferred) for the "java" MBean server.
        MBeanServer mbs = MBeanServerFactory.newMBeanServer();
        mBeanServerRegistry.register("java", mbs, null);
        assertEquals(1L, mbs.getAttribute(new ObjectName("zorka:type=ZorkaStats,name=Diagnostic"), "ExtErrors"));
    }
}
