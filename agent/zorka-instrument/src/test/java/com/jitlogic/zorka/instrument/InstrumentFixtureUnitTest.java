package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.core.spy.SpyMatcher;
import com.jitlogic.zorka.instrument.test.modules.GoodTestModule;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import java.io.File;
import java.util.Collections;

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
}
