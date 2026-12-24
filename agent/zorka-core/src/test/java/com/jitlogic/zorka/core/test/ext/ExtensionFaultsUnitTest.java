package com.jitlogic.zorka.core.test.ext;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.Spy;
import com.jitlogic.zorka.api.SpyProcessor;
import com.jitlogic.zorka.core.ext.GuardedTask;
import com.jitlogic.zorka.core.ext.ModuleFaults;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.ZorkaControl;
import com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyException;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.ext.ExtensionStatus;
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.test.ext.support.BuiltinTestModules;
import com.jitlogic.zorka.core.test.ext.support.TestExtJar;
import com.jitlogic.zorka.core.test.spy.support.AnnotatedFixture;
import com.jitlogic.zorka.core.test.spy.support.ann.Mark;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invoke;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.invokeStatic;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.readResource;
import static org.junit.Assert.*;

/**
 * Extensions in a running agent: registry wiring, the guard, the trip, Zabbix Keys and built-in attribution. The jars
 * are written before the agent starts, so the guard runs on classes of an Extension class loader.
 */
public class ExtensionFaultsUnitTest extends ZorkaFixture {

    private final File extDir;

    public ExtensionFaultsUnitTest() throws IOException {
        extDir = Files.createTempDirectory("zorka-ext").toFile();
        TestExtJar.extension(extDir, "okext.jar", "okext", "okext", "OkCatalog");
        TestExtJar.extension(extDir, "nsext.jar", "nsext", "nsext", "NsCatalog");
        TestExtJar.extension(extDir, "linkext.jar", "linkext", "linkext", "LinkCatalog");
        configProperties.setProperty("zorka.ext.dir", extDir.getPath());
        configProperties.setProperty("extensions", "okext, nsext, linkext");
        configProperties.setProperty("ext.linkext.policy", "warn");
        configProperties.setProperty("ext.error.limit", "3");
        configProperties.setProperty("modules", "builtin/fail, okext/main, okext/second, nsext/a, linkext/main");
        configProperties.setProperty("zabbix", "no");
    }

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(BuiltinTestModules.CATALOG);
    }

    private MemoryTrapper trapper;
    private ExecutorService main;
    private ZorkaTrapper oldTrapper;

    @Before
    public void setUp() {
        AgentDiagnostics.clear(AgentDiagnostics.EXT_ERRORS);
        main = Executors.newSingleThreadExecutor();
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
    }

    @After
    public void tearDown() throws IOException {
        main.shutdownNow();
        trapper.drain();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        ZorkaUtil.rmrf(extDir);
    }

    private List<String> logs(ZorkaLogLevel level, String text) {
        List<String> rslt = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            String msg = m.getMsg() + (m.getE() != null ? " " + m.getE() : "");
            if (m.getLogLevel() == level && msg.contains(text)) {
                rslt.add(msg);
            }
        }
        return rslt;
    }

    /** Runs the enter chain of a registered spy definition on a record, as the submitter does. */
    private Map<String, Object> run(String sdef, Map<String, Object> rec) {
        for (SpyProcessor p : spyTransformer.getSdef(sdef).getProcessors(Spy.ON_ENTER)) {
            rec = p.process(rec);
            if (rec == null) {
                break;
            }
        }
        return rec;
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private ModuleFaults faults(String moduleId) {
        for (ModuleSlot s : registry().slots()) {
            if (s.id().equals(moduleId)) {
                return s.faults();
            }
        }
        throw new AssertionError("no module " + moduleId);
    }

    private GuardedTask okextTask() {
        for (Runnable r : taskScheduler.getScheduled()) {
            if (r instanceof GuardedTask) {
                return (GuardedTask) r;
            }
        }
        throw new AssertionError("no guarded task in " + taskScheduler.getScheduled());
    }

    /** What a Zabbix request gets from the dispatcher over the agent's key registry. */
    static class Reply implements ZorkaCallback {
        Object result;
        Throwable error;

        @Override
        public void handleResult(Object rslt) {
            result = rslt;
        }

        @Override
        public void handleError(Throwable e) {
            error = e;
        }
    }

    private Reply zabbix(String request) {
        ZabbixKeyDispatcher d = new ZabbixKeyDispatcher(agentInstance.getZabbixKeyRegistry(), null, Runnable::run,
                main, 5000);
        Reply r = new Reply();
        d.dispatch(request, r);
        return r;
    }

    private ZabbixKeyInfo key(String name) {
        return agentInstance.getZabbixKeyRegistry().lookup(name);
    }

    private void trip(Extension ext) throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            run("okext.sdef", rec("THROW", true));
        }
        assertEquals(ExtensionStatus.TRIPPED, ext.status());
        assertTrue(ext.awaitStop(5000));
    }

    private ExtensionManager extensions() {
        return agentInstance.getExtensionManager();
    }

    private ModuleRegistry registry() {
        return agentInstance.getModuleManager().registry();
    }

    @Test
    public void extensionModulesAreCreatedFromTheExtensionLoaderAfterBuiltinEntries() {
        Extension ok = extensions().extension("okext");
        assertEquals(ExtensionStatus.LOADED, ok.status());
        assertSame(ok.classLoader(), registry().get("okext/main").getClass().getClassLoader());
        assertNotNull(registry().get("okext/second"));
        assertNotNull(registry().get("nsext/a"));

        assertEquals(BuiltinTestModules.ShadowModule.class.getName(), registry().entry("nsext/builtin").className());
        assertNull(registry().entry("other/b"));
    }

    @Test
    public void guardCountsErrorsAndPassesTheRecordOn() {
        Map<String, Object> r = rec("THROW", true);
        assertSame(r, run("okext.sdef", r));
        assertEquals(1L, run("okext.sdef", rec()).get("OKEXT"));
        run("okext.sdef", rec("THROW", true));

        Extension ext = extensions().extension("okext");
        assertEquals(2, faults("okext/main").errors());
        assertEquals(2, ext.errors());
        assertEquals(2, AgentDiagnostics.get(AgentDiagnostics.EXT_ERRORS));
        assertEquals(ExtensionStatus.LOADED, ext.status());
        assertEquals("first error at WARN, later ones at DEBUG", 1,
                logs(ZorkaLogLevel.WARN, "Error in module okext/main").size());
        assertTrue(logs(ZorkaLogLevel.WARN, "Error in module okext/main").get(0).contains("okext boom"));
    }

    @Test
    public void annotationHandlerAndItsProcessorsAreGuardedAndStopWithTheTrip() throws Exception {
        String fixture = AnnotatedFixture.class.getName();
        List<String> asked = new ArrayList<String>();
        AtomicInteger runs = new AtomicInteger();
        SpyProcessor failing = rec -> {
            runs.incrementAndGet();
            throw new IllegalStateException("annotation boom");
        };
        // The stop action is not run: the trip alone, before the asynchronous stop, has to silence the handler.
        Spy guarded = faults("okext/main").guard(spy, registration -> { });
        guarded.onAnnotations(Mark.class.getPackage().getName(), m -> {
            asked.add(m.methodName());
            return Collections.singletonList(guarded.instance("ann").onEnter(failing));
        });

        for (int i = 0; i < 5; i++) {
            assertEquals("the application is not affected", "t21.5",
                    invokeStatic(spyTransformer, fixture, "staticParams", 1.5, 2L, "t"));
        }

        Extension ext = extensions().extension("okext");
        assertEquals(3, ext.errors());
        assertEquals(ExtensionStatus.TRIPPED, ext.status());
        assertEquals("no runs after the trip", 3, runs.get());

        assertFalse(asked.isEmpty());
        asked.clear();
        assertNull("not instrumented in another loader", spyTransformer.transform(new ClassLoader() { },
                fixture.replace('.', '/'), null, null, readResource(fixture.replace('.', '/') + ".class")));
        assertEquals("handler calls after the trip", Collections.emptyList(), asked);
    }

    @Test
    public void tripAtLimitStopsModulesOnceOffTheCallingThread() throws Exception {
        Extension ext = extensions().extension("okext");
        trip(ext);

        assertEquals(1, logs(ZorkaLogLevel.ERROR, "tripped").size());
        assertEquals(3, AgentDiagnostics.get(AgentDiagnostics.EXT_ERRORS));

        // Processors are no-ops now: nothing runs, nothing is counted.
        assertNull(run("okext.sdef", rec()).get("OKEXT"));
        run("okext.sdef", rec("THROW", true));
        assertEquals(3, ext.errors());

        List<String> stops = logs(ZorkaLogLevel.INFO, "okext stop");
        assertEquals(2, stops.size());
        assertTrue(stops.get(0), stops.get(0).startsWith("okext stop okext/second on ZORKA-ext"));
        assertTrue(stops.get(1), stops.get(1).startsWith("okext stop okext/main on ZORKA-ext"));
        assertNotNull("other Extensions keep running", registry().get("nsext/a"));

        agentInstance.getModuleManager().stop();
        assertEquals("stop hooks run once", 2, logs(ZorkaLogLevel.INFO, "okext stop").size());
    }

    @Test
    public void stopThreadCarriesNoStateOfTheTrippingThread() throws Exception {
        final AtomicReference<ClassLoader> stopTccl = new AtomicReference<ClassLoader>();
        final AtomicReference<Object> stopLocal = new AtomicReference<Object>();
        final InheritableThreadLocal<Object> appLocal = new InheritableThreadLocal<Object>();
        extensions().setStopAction(ext -> {
            stopTccl.set(Thread.currentThread().getContextClassLoader());
            stopLocal.set(appLocal.get());
        });

        Thread app = Thread.currentThread();
        ClassLoader oldTccl = app.getContextClassLoader();
        ClassLoader appTccl = new URLClassLoader(new URL[0], oldTccl);
        app.setContextClassLoader(appTccl);
        appLocal.set("request context");
        try {
            trip(extensions().extension("okext"));
        } finally {
            app.setContextClassLoader(oldTccl);
            appLocal.remove();
        }

        assertNotNull(stopTccl.get());
        assertNotSame(appTccl, stopTccl.get());
        assertNull(stopLocal.get());
    }

    @Test
    public void modulesOfTrippedExtensionAreNotCreated() throws Exception {
        agentInstance.getModuleManager().stop();
        configProperties.setProperty("modules", "okext/main");
        agentInstance.getModuleManager().start();
        Extension ext = extensions().extension("okext");
        trip(ext);
        long ce = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        try {
            registry().create("okext/second");
            fail("created a Module of a tripped Extension");
        } catch (ModuleException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("extension okext tripped"));
        }

        assertNull(registry().get("okext/second"));
        assertEquals(1, logs(ZorkaLogLevel.WARN, "okext/second").size());
        assertEquals("refusal is not counted", ce, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertEquals(0, ext.configErrors());
    }

    @Test
    public void scheduledTaskIsGuarded() throws Exception {
        GuardedTask task = okextTask();
        task.run();
        assertEquals(0, faults("okext/main").errors());

        configProperties.setProperty("okext.task.throw", "yes");
        task.run();
        assertEquals(1, faults("okext/main").errors());
        assertEquals(1, extensions().extension("okext").errors());

        configProperties.remove("okext.task.throw");
        trip(extensions().extension("okext"));
        long errors = extensions().extension("okext").errors();
        configProperties.setProperty("okext.task.throw", "yes");
        task.run();
        assertEquals("a tripped task does nothing", errors, extensions().extension("okext").errors());
    }

    @Test
    public void linkErrorOfWarnLoadedExtensionIsCounted() {
        Map<String, Object> r = run("linkext.sdef", rec());
        assertNull(r.get("LINKEXT"));
        assertEquals(1, extensions().extension("linkext").errors());
        assertTrue(logs(ZorkaLogLevel.WARN, "Error in module linkext/main").get(0)
                .contains("NoClassDefFoundError"));
    }

    @Test
    public void constructorFailureCountsConfigErrorsAndExtensionStaysLoaded() {
        Extension ext = extensions().extension("okext");
        long ce = ext.configErrors();
        agentInstance.getModuleManager().stop();
        configProperties.setProperty("okext.ctor.throw", "yes");
        agentInstance.getModuleManager().start();

        assertNull(registry().get("okext/main"));
        assertEquals(ce + 1, ext.configErrors());
        assertEquals(ExtensionStatus.LOADED, ext.status());
    }

    @Test
    public void extensionKeysMustBeNamespaced() {
        Extension ns = extensions().extension("nsext");
        assertEquals("nsext/a", key("nsext.ok").owner());
        assertSame(ns, key("nsext.ok").extension());
        assertEquals("ok", zabbix("nsext.ok").result);
        assertNull(key("other.key"));
        assertEquals("core", key("zorka.version").owner());
        assertNull(key("zorka.version").extension());
        // 2 refused catalog entries, 2 keys outside the namespace
        assertEquals(4, ns.configErrors());
    }

    @Test
    public void builtinKeyReplacesExtensionKeyCreatedBefore() {
        Extension ns = extensions().extension("nsext");
        assertEquals("nsext/a", key("nsext.shadow").owner());
        long ce = AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);

        registry().create("nsext/builtin");

        assertEquals("nsext/builtin", key("nsext.shadow").owner());
        assertEquals("builtin", zabbix("nsext.shadow").result);
        assertEquals(5, ns.configErrors());
        assertEquals(ce + 1, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
        assertEquals(1, logs(ZorkaLogLevel.ERROR, "refused: built-in module nsext/builtin has it").size());
    }

    @Test
    public void extensionKeyCannotShadowBuiltinKeyCreatedBefore() {
        agentInstance.getModuleManager().stop();
        configProperties.setProperty("modules", "nsext/builtin, nsext/a");
        agentInstance.getModuleManager().start();

        assertEquals("nsext/builtin", key("nsext.shadow").owner());
        assertEquals(1, logs(ZorkaLogLevel.ERROR, "Zabbix key 'nsext.shadow' of nsext/a").size());
    }

    @Test
    public void throwingExtensionKeyIsCounted() {
        Reply r = zabbix("okext.fail");
        assertTrue(r.error instanceof IllegalStateException);
        assertEquals(1, faults("okext/main").errors());
        assertEquals(1, extensions().extension("okext").errors());
        assertEquals(1, AgentDiagnostics.get(AgentDiagnostics.EXT_ERRORS));
    }

    @Test
    public void trippedExtensionKeysAreNotSupported() throws Exception {
        assertEquals(0L, zabbix("okext.calls").result);
        trip(extensions().extension("okext"));

        Reply r = zabbix("okext.calls");
        assertNull(r.result);
        assertTrue(r.error instanceof ZabbixKeyException);
        assertEquals("extension okext tripped", r.error.getMessage());
        assertEquals("ok", zabbix("nsext.ok").result);
    }

    @Test
    public void builtinProcessorErrorsAreAttributedAndNeverTrip() throws Exception {
        Object obj = instantiate(spyTransformer, BytecodeInstrumentationFixture.TCLASS1);
        for (int i = 0; i < 5; i++) {
            invoke(obj, "trivialMethod");
        }

        assertEquals(5, faults("builtin/fail").errors());
        assertNull(faults("builtin/fail").extension());
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.EXT_ERRORS));
        assertEquals(1, logs(ZorkaLogLevel.WARN, "Error in module builtin/fail").size());
        assertTrue(logs(ZorkaLogLevel.ERROR, "Error processing record").isEmpty());
        for (Extension e : extensions().extensions()) {
            assertNotEquals(ExtensionStatus.TRIPPED, e.status());
        }

        run("okext.sdef", rec("THROW", true));
        ZorkaControl control = new ZorkaControl("java", "zorka:type=ZorkaControl", agentInstance);
        // JSONWriter escapes '/' (valid JSON)
        assertEquals("{\"builtin\\/fail\":5,\"okext\\/main\":1}", control.getModuleErrors());
    }

    @Test
    public void moduleErrorsAreEmptyWithoutRegistry() {
        agentInstance.getModuleManager().stop();
        assertEquals("{}", new ZorkaControl("java", "zorka:type=ZorkaControl", agentInstance).getModuleErrors());
    }
}
