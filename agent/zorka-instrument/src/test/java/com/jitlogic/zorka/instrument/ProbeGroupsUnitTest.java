package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.core.mod.ModuleContextImpl;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.test.modules.GroupTestModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.FixtureGolden;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.io.IOException;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Probe Groups through fixture Modules ({@link TestModules#groups()}): what a Module registers per configuration is
 * compared with {@code src/test/resources/fixtures/groups/<case>.txt}, in the format of the golden files (leading
 * {@code prop <key> = <value>} lines configure the agent; {@code -Dmodules.golden.update=true} rewrites the files).
 */
public class ProbeGroupsUnitTest {

    /** Runs the case's Modules with the case file's properties and compares the snapshot with the file. */
    private static void check(String name, String modules, Consumer<InstrumentFixture> more) throws IOException {
        FixtureGolden.check("groups", TestModules.groups(), name, modules, more);
    }

    private static GroupTestModules.Groups groups(InstrumentFixture f) {
        return f.module(GroupTestModules.Groups.class);
    }

    @Test
    public void testDefaultsRegisterPlainGroupAndUngroupedProbesOnly() throws IOException {
        check("defaults", "test/groups", f -> {
            assertTrue(groups(f).plain.enabled());
            assertFalse(groups(f).opt.enabled());
            assertTrue(f.sdefs().containsKey("FX_PLAIN"));
            assertFalse(f.sdefs().containsKey("FX_OPT"));
        });
    }

    @Test
    public void testPlainGroupOffRegistersNoProbeOfIt() throws IOException {
        check("plain-off", "test/groups", f -> {
            assertFalse(groups(f).plain.enabled());
            assertFalse(f.sdefs().containsKey("FX_PLAIN"));
        });
    }

    @Test
    public void testOptionalSwitchTurnsOptionalGroupsOn() throws IOException {
        check("optional-on", "test/groups", f -> {
            assertTrue(groups(f).plain.enabled());
            assertTrue(groups(f).opt.enabled());
            assertTrue(f.sdefs().containsKey("FX_PLAIN"));
            assertTrue(f.sdefs().containsKey("FX_OPT"));
        });
    }

    @Test
    public void testOptionalGroupOffByItsOwnKeyEvenWithOptionalSwitch() throws IOException {
        check("optional-on-group-off", "test/groups", f -> {
            assertFalse(groups(f).opt.enabled());
            assertFalse(f.sdefs().containsKey("FX_OPT"));
        });
    }

    @Test
    public void testOptionalGroupOnByItsOwnKeyAlone() throws IOException {
        check("group-on", "test/groups", f -> {
            assertTrue(groups(f).opt.enabled());
            assertTrue(f.sdefs().containsKey("FX_OPT"));
        });
    }

    @Test
    public void testModulesJoiningOneGroupShareItsKeyAndState() throws IOException {
        check("shared", "test/shared-a,test/shared-b", f -> {
            GroupTestModules.SharedA a = f.module(GroupTestModules.SharedA.class);
            GroupTestModules.SharedB b = f.module(GroupTestModules.SharedB.class);
            assertTrue(a.shared.enabled());
            assertEquals(a.shared.enabled(), b.shared.enabled());
        });
    }

    @Test
    public void testSharedGroupOffRegistersNothingOfEitherModule() throws IOException {
        check("shared-off", "test/shared-a,test/shared-b", f -> {
            assertFalse(f.module(GroupTestModules.SharedA.class).shared.enabled());
            assertFalse(f.module(GroupTestModules.SharedB.class).shared.enabled());
            assertTrue(f.sdefs().isEmpty());
        });
    }

    @Test
    public void testModuleDeclaringConflictingGroupKindIsNotCreated() {
        try (InstrumentFixture f = InstrumentFixture.builder().catalog(TestModules.groups())
                .modules("test/groups").start()) {
            long before = f.configErrors();
            try {
                f.agent().getModuleManager().registry().create("test/group-conflict");
                fail("conflicting group kind must fail the creation");
            } catch (ModuleException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("fx.plain"));
            }
            assertEquals(1, f.configErrors() - before);
            assertFalse(f.createdModules().contains("test/group-conflict"));
        }
    }

    @Test
    public void testInvalidGroupNameIsRejected() {
        try (InstrumentFixture f = InstrumentFixture.builder().catalog(TestModules.groups())
                .modules("test/groups").start()) {
            ModuleContextImpl ctx = f.slots().get(0).context();
            for (String bad : new String[]{"", "Upper", "a b", "a..b", ".a", "a.", "a/b", null}) {
                try {
                    ctx.group(bad);
                    fail("group name '" + bad + "' must be rejected");
                } catch (IllegalArgumentException e) {
                    // expected
                }
            }
            assertEquals("a-b_c.d1", ctx.group("a-b_c.d1").name());
        }
    }

    @Test
    public void testDefinitionOfAnotherGroupCannotBeAdded() {
        try (InstrumentFixture f = InstrumentFixture.builder().catalog(TestModules.groups())
                .modules("test/groups").start()) {
            GroupTestModules.Groups m = groups(f);
            SpyDefinition ofA = ((SpyDefinition) f.agent().getSpyLib().instrument("X")).withGroup("a", false);

            try {
                m.opt.add(ofA);     // the optional group is off, the rule applies all the same
                fail("a definition of group a cannot join fx.opt");
            } catch (IllegalArgumentException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("a"));
            }
            try {
                m.plain.add(ofA);
                fail("a definition of group a cannot join fx.plain");
            } catch (IllegalArgumentException e) {
                // expected
            }
            m.plain.add(((SpyDefinition) f.agent().getSpyLib().instrument("Y")).withGroup("fx.plain", false));
            assertEquals("fx.plain", ((SpyDefinition) f.sdefs().get("Y")).getGroup());
        }
    }

    @Test
    public void testGroupDeclaredTwiceByOneModuleIsTheSameGroup() {
        try (InstrumentFixture f = InstrumentFixture.builder().catalog(TestModules.groups())
                .modules("test/groups").start()) {
            ModuleSlot slot = f.slots().get(0);
            ProbeGroup again = slot.context().group("fx.plain");
            assertSame(groups(f).plain, again);
            assertEquals(2, slot.groups().size());
        }
    }
}
