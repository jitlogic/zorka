package com.jitlogic.zorka.ext.testkit;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionStatus;
import com.jitlogic.zorka.core.ext.policy.PolicyViolation;
import com.jitlogic.zorka.ext.testkit.fixture.ExitingFixture;
import com.jitlogic.zorka.ext.testkit.fixture.KitCatalog;
import com.jitlogic.zorka.ext.testkit.fixture.KitModule;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Every member of {@link ExtensionTestKit}, on the fixture Extension {@code kit}. */
public class ExtensionTestKitUnitTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private ExtensionTestKit kit;

    @Before
    public void setUp() {
        kit = ExtensionTestKit.forCatalog("kit", new KitCatalog());
    }

    @After
    public void tearDown() {
        kit.close();
    }

    private static Map<String, Object> rec(Object... kv) {
        Map<String, Object> m = new HashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    // Lifecycle

    @Test
    public void membersNeedAStartedKit() {
        for (Runnable r : Arrays.<Runnable>asList(
                () -> kit.extension(),
                () -> kit.trigger("com.example.kit.Target"),
                () -> kit.module("kit/main"),
                () -> kit.spyDefinitions(),
                () -> kit.matches("kit.sdef", "com.example.kit.Target", "run"))) {
            try {
                r.run();
                fail("member worked before start");
            } catch (IllegalStateException e) {
                // expected
            }
        }
    }

    @Test
    public void configIsFluentAndOnlyBeforeStart() {
        assertSame(kit, kit.config("ext.error.limit", "7"));
        assertSame(kit, kit.start());
        try {
            kit.config("ext.error.limit", "8");
            fail("config after start");
        } catch (IllegalStateException e) {
            // expected
        }
    }

    @Test
    public void membersFailAfterStopAndStopIsIdempotent() {
        kit.start();
        kit.stop();
        kit.stop();
        kit.close();
        try {
            kit.spyDefinitions();
            fail("member worked after stop");
        } catch (IllegalStateException e) {
            // expected
        }
    }

    @Test
    public void startedCatalogExtensionIsLoaded() {
        kit.start();
        Extension ext = kit.extension();
        assertEquals("kit", ext.id());
        assertEquals(ExtensionStatus.LOADED, ext.status());
        assertTrue(ext.isAttached());
    }

    // Triggers, Modules, definitions

    @Test
    public void triggerCreatesModuleOnceByClassNamePrefix() {
        kit.start();
        assertEquals(Collections.<String>emptyList(), kit.trigger("com.example.other.Target"));
        assertEquals(Collections.singletonList("kit/main"), kit.trigger("com.example.kit.Target"));
        assertEquals("created already", Collections.<String>emptyList(), kit.trigger("com.example.kit.Other"));
    }

    @Test
    public void moduleCreatesByIdAndRejectsUnknownIds() {
        kit.start();
        AgentModule m = kit.module("kit/main");
        assertTrue(m instanceof KitModule);
        assertSame(m, kit.module("kit/main"));
        try {
            kit.module("kit/none");
            fail("unknown module");
        } catch (ModuleException e) {
            // expected
        }
    }

    @Test
    public void spyDefinitionsAreRegisteredWithTheModule() {
        kit.start();
        assertEquals(Collections.<String>emptyList(), kit.spyDefinitions());
        kit.module("kit/main");
        assertEquals(Collections.singletonList("kit.sdef"), kit.spyDefinitions());
    }

    @Test
    public void matchesByClassAndMethodName() {
        kit.start();
        kit.module("kit/main");
        assertTrue(kit.matches("kit.sdef", "com.example.kit.Target", "run"));
        assertFalse(kit.matches("kit.sdef", "com.example.kit.Target", "walk"));
        assertFalse(kit.matches("kit.sdef", "com.example.kit.Other", "run"));
        try {
            kit.matches("kit.none", "com.example.kit.Target", "run");
            fail("unknown definition");
        } catch (IllegalArgumentException e) {
            // expected
        }
    }

    // Chains, keys, logs

    @Test
    public void runExecutesTheStageChainInsideATraceAndCollectsItsAttributes() {
        kit.start();
        kit.module("kit/main");

        Map<String, Object> r = kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec());

        assertEquals("kit-1", r.get("KIT"));
        assertEquals(Collections.singletonMap("kit.attr", (Object) "kit-1"), kit.traceAttrs());

        Map<String, Object> ret = kit.run("kit.sdef", ExtensionTestKit.Stage.RETURN, rec());
        assertEquals(Boolean.TRUE, ret.get("RET"));
        assertTrue("attributes are of the last run", kit.traceAttrs().isEmpty());
    }

    @Test
    public void runStopsAtAProcessorReturningNull() {
        kit.start();
        kit.module("kit/main");

        assertNull(kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec("STOP", true)));
        assertTrue(kit.traceAttrs().isEmpty());
        assertEquals("0", kit.zabbix("kit.calls[]"));
    }

    @Test
    public void runRejectsUnknownDefinitions() {
        kit.start();
        try {
            kit.run("kit.none", ExtensionTestKit.Stage.ENTER, rec());
            fail("unknown definition");
        } catch (IllegalArgumentException e) {
            // expected
        }
    }

    @Test
    public void guardCountsErrorsAndPassesTheRecordOn() {
        kit.start();
        kit.module("kit/main");

        Map<String, Object> r = rec("THROW", true);
        assertSame(r, kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, r));

        assertEquals(1, kit.extension().errors());
        assertEquals(ExtensionStatus.LOADED, kit.extension().status());
        assertTrue(kit.traceAttrs().isEmpty());
    }

    @Test
    public void zabbixAnswersKeysOfCreatedModules() {
        kit.start();
        assertEquals("unknown key", "ZBX_NOTSUPPORTED", kit.zabbix("kit.calls[]"));
        kit.module("kit/main");
        assertEquals("0", kit.zabbix("kit.calls[]"));
        kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec());
        assertEquals("1", kit.zabbix("kit.calls[]"));
    }

    @Test
    public void errorLimitTripsTheExtensionAndRunReturnsAfterItsStop() {
        kit.config("ext.error.limit", "2").start();
        kit.module("kit/main");

        kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec("THROW", true));
        assertEquals(ExtensionStatus.LOADED, kit.extension().status());
        kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec("THROW", true));

        assertEquals(ExtensionStatus.TRIPPED, kit.extension().status());
        assertEquals("ZBX_NOTSUPPORTED", kit.zabbix("kit.calls[]"));
        assertEquals("stop hook has run when run() returns", Collections.singletonList("INFO kit/main: kit stopped after 0 calls"),
                kit.logLines());
        assertNull("tripped chains do nothing", kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec()).get("KIT"));
    }

    @Test
    public void logLinesCaptureTheModulesOfTheExtensionAndSurviveStop() {
        kit.start();
        kit.module("kit/main");
        kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec());
        assertTrue(kit.logLines().isEmpty());

        kit.stop();

        assertEquals(Collections.singletonList("INFO kit/main: kit stopped after 1 calls"), kit.logLines());
    }

    @Test
    public void logLinesKeepBracesThatComeFromArguments() {
        kit.start();
        kit.module("kit/main");
        kit.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec("LOG", "{}"));
        assertEquals(Collections.singletonList("INFO kit/main: got {}"), kit.logLines());
    }

    @Test
    public void aLaterKitDoesNotSeeTheLogOfEarlierOnes() {
        kit.start();
        kit.module("kit/main");
        kit.stop();
        assertEquals(1, kit.logLines().size());

        ExtensionTestKit second = ExtensionTestKit.forCatalog("kit", new KitCatalog()).start();
        try {
            assertTrue(second.logLines().isEmpty());
        } finally {
            second.close();
        }
    }

    // Jars

    @Test
    public void forJarLoadsTheExtensionThroughTheRealLoader() throws Exception {
        File jar = FixtureJar.jar(tmp.newFolder(), "kit.jar", FixtureJar.kitManifest(), KitCatalog.class, KitModule.class);

        try (ExtensionTestKit k = ExtensionTestKit.forJar(jar).start()) {
            Extension ext = k.extension();
            assertEquals("kit", ext.id());
            assertEquals("1.2.3", ext.version());
            assertEquals(ExtensionStatus.LOADED, ext.status());
            assertFalse(ext.isAttached());

            assertEquals(Collections.singletonList("kit/main"), k.trigger("com.example.kit.Target"));
            AgentModule module = k.module("kit/main");
            assertSame(ext.classLoader(), module.getClass().getClassLoader());
            assertNotSame(KitModule.class, module.getClass());

            assertEquals("kit-1", k.run("kit.sdef", ExtensionTestKit.Stage.ENTER, rec()).get("KIT"));
            assertEquals("1", k.zabbix("kit.calls[]"));
        }
    }

    @Test
    public void forJarDoesNotStartThroughARefusedJar() throws Exception {
        File jar = FixtureJar.jar(tmp.newFolder(), "kit.jar", FixtureJar.kitManifest(), KitCatalog.class,
                KitModule.class, ExitingFixture.class);

        try (ExtensionTestKit k = ExtensionTestKit.forJar(jar).start()) {
            assertEquals(ExtensionStatus.REFUSED, k.extension().status());
            assertTrue(k.extension().reason(), k.extension().reason().contains("policy violation"));
            assertTrue(k.trigger("com.example.kit.Target").isEmpty());
        }
    }

    @Test
    public void forJarNeedsAnExtensionId() throws Exception {
        File jar = FixtureJar.jar(tmp.newFolder(), "none.jar", new String[0], KitModule.class);
        try {
            ExtensionTestKit.forJar(jar);
            fail("jar without id");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Zorka-Extension-Id"));
        }
    }

    // Policy

    @Test
    public void policyOfJarAndClassesDirectory() throws Exception {
        File ok = FixtureJar.jar(tmp.newFolder(), "ok.jar", FixtureJar.kitManifest(), KitCatalog.class, KitModule.class);
        File bad = FixtureJar.jar(tmp.newFolder(), "bad.jar", FixtureJar.kitManifest(), KitCatalog.class,
                KitModule.class, ExitingFixture.class);
        File badDir = FixtureJar.classesDir(tmp.newFolder(), ExitingFixture.class);

        assertTrue(ExtensionTestKit.policy(ok).isEmpty());
        ExtensionTestKit.assertPolicy(ok);

        List<PolicyViolation> violations = ExtensionTestKit.policy(bad);
        assertEquals(1, violations.size());
        assertEquals("java.lang.System.exit", violations.get(0).target());
        assertEquals(violations, ExtensionTestKit.policy(badDir));
    }

    @Test
    public void assertPolicyListsEveryViolation() throws Exception {
        File badDir = FixtureJar.classesDir(tmp.newFolder(), ExitingFixture.class);
        try {
            ExtensionTestKit.assertPolicy(badDir);
            fail("violations pass");
        } catch (AssertionError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("forbidden java.lang.System.exit"));
        }
    }
}
