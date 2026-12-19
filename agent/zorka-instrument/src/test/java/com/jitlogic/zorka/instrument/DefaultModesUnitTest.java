package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The agent's defaults for a configuration that sets neither {@code modules} nor {@code modules.auto}. */
public class DefaultModesUnitTest {

    @Test
    public void defaultConfigurationCreatesInit() {
        try (InstrumentFixture f = InstrumentFixture.builder().unset("modules", "modules.auto").start()) {
            assertTrue(f.createdModules().toString(), f.createdModules().contains("init"));
            assertEquals(0, f.configErrors());
        }
    }

    @Test
    public void defaultConfigurationCreatesTriggeredModule() {
        try (InstrumentFixture f = InstrumentFixture.builder().unset("modules", "modules.auto").start()) {
            assertFalse(f.createdModules().contains("jdbc/h2"));
            f.agent().getModuleManager().probe("org.h2.Driver");
            assertTrue(f.createdModules().toString(), f.createdModules().contains("jdbc/h2"));
        }
    }

    @Test
    public void triggersAreOffWithModulesAutoNo() {
        try (InstrumentFixture f = InstrumentFixture.builder().unset("modules").prop("modules.auto", "no").start()) {
            f.agent().getModuleManager().probe("org.h2.Driver");
            assertFalse(f.createdModules().toString(), f.createdModules().contains("jdbc/h2"));
        }
    }
}
