package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.test.modules.GoodTestModule;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.core.spy.TracerLib;
import org.junit.Test;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class InstrumentFixtureUnitTest {

    @Test
    public void startsModulesGivenByIdAndExposesWhatTheyRegistered() {
        try (InstrumentFixture f = InstrumentFixture.builder()
                .catalog(TestModules.catalog()).modules("test/good").start()) {
            assertEquals(Collections.singletonList("test/good"), f.createdModules());
            assertNotNull(f.module(GoodTestModule.class));
            assertEquals(0, f.configErrors());

            SpyDefinition sdef = f.sdefs().get("TEST_GOOD");
            assertNotNull("sdefs: " + f.sdefs().keySet(), sdef);
            assertEquals(1, sdef.getMatcherSet().getMatchers().size());

            boolean excluded = false;
            for (SpyMatcher m : f.tracerMatchers()) {
                if (m.hasFlags(SpyMatcher.EXCLUDE_MATCH) && m.getClassPattern().matcher("com.example.fakeapp.X").matches()) {
                    excluded = true;
                }
            }
            assertTrue("tracer matchers: " + f.tracerMatchers(), excluded);
        }
    }

    @Test
    public void reportsFailingModuleAsConfigErrorAndDoesNotRegisterIt() {
        try (InstrumentFixture f = InstrumentFixture.builder()
                .catalog(TestModules.catalog()).modules("test/failing", "test/good").start()) {
            assertEquals(Collections.singletonList("test/good"), f.createdModules());
            assertEquals(1, f.configErrors());
        }
    }

    @Test
    public void withoutModulesAgentRunsInBshModeAndLoadsNothing() {
        try (InstrumentFixture f = InstrumentFixture.builder().catalog(TestModules.catalog()).start()) {
            assertTrue(f.createdModules().isEmpty());
            assertNull(f.module(GoodTestModule.class));
            assertTrue(f.sdefs().isEmpty());
        }
    }

    @Test
    public void propOverridesBaseProperties() {
        try (InstrumentFixture f = InstrumentFixture.builder().prop("zorka.hostname", "other").start()) {
            assertEquals("other", f.agent().getConfig().stringCfg("zorka.hostname", null));
        }
    }

    @Test
    public void closeDeletesTempHomeAndInvalidatesTheFixture() {
        InstrumentFixture f = InstrumentFixture.builder().catalog(TestModules.catalog()).modules("test/good").start();
        File home = f.home();
        assertTrue(home.isDirectory());
        f.close();
        assertFalse(home.exists());
        try {
            f.createdModules();
            fail("expected IllegalStateException");
        } catch (IllegalStateException e) {
            // expected
        }
    }

    @Test
    public void tracerAndDtraceFlagsReachTheConfig() {
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).dtrace(true).start()) {
            assertTrue(f.agent().getConfig().boolCfg("tracer", false));
            assertTrue(f.agent().getConfig().boolCfg("tracer.distributed", false));
        }
        try (InstrumentFixture f = InstrumentFixture.builder().start()) {
            assertFalse(f.agent().getConfig().boolCfg("tracer", true));
            assertFalse(f.agent().getConfig().boolCfg("tracer.distributed", true));
        }
    }

    @Test
    public void runExecutesStagesInsideATraceAndExposesItsAttributes() {
        try (InstrumentFixture f = InstrumentFixture.builder().tracer(true).start()) {
            SpyLib spy = f.agent().getSpyLib();
            TracerLib tracer = f.agent().getTracerLib();
            spy.add(spy.instrument("TEST_RUN")
                .onEnter(tracer.begin("test", 0), tracer.attr("a", "A"))
                .onSubmit(spy.format("S", "${A}-submitted"), tracer.attr("s", "S"))
                .include(spy.byMethod("com.example.fakeapp.FakeAppClass", "run")));

            Map<String, Object> rec = new HashMap<String, Object>();
            rec.put("A", "x");
            Map<String, Object> out = f.run("TEST_RUN", rec, SpyLib.ON_ENTER, SpyLib.ON_SUBMIT);

            assertEquals("x-submitted", out.get("S"));
            assertNotNull(out.get(".CTX"));
            assertEquals((1 << SpyLib.ON_ENTER) | (1 << SpyLib.ON_SUBMIT), out.get(".STAGES"));
            assertEquals("x", f.traceAttrs().get("a"));
            assertEquals("x-submitted", f.traceAttrs().get("s"));
        }
    }

    @Test
    public void zabbixAnswersAKeyOfACreatedModule() {
        try (InstrumentFixture f = InstrumentFixture.builder().modules("zabbix").start()) {
            assertEquals(1, f.zabbix("agent.ping"));
        }
    }
}
