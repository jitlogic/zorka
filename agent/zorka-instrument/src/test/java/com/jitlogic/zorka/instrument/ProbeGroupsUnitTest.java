package com.jitlogic.zorka.instrument;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.api.ProbeGroup;
import com.jitlogic.zorka.core.mod.ModuleContextImpl;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.spy.SpyDefinition;
import com.jitlogic.zorka.instrument.test.modules.GroupTestModules;
import com.jitlogic.zorka.instrument.test.modules.TestModules;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.ModuleSnapshot;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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

    private static final String PROP = "prop ";

    private static File root() {
        return new File(System.getProperty("basedir", "."), "src/test/resources/fixtures/groups");
    }

    /** Runs the case's Modules with the case file's properties and compares the snapshot with the file. */
    private static void check(String name, String modules, Consumer<InstrumentFixture> more) throws IOException {
        File file = new File(root(), name + ".txt");
        List<String> expected = new ArrayList<String>();
        List<String> props = new ArrayList<String>();
        if (file.isFile()) {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                if (line.startsWith(PROP)) {
                    props.add(line);
                } else if (!line.trim().isEmpty()) {
                    expected.add(line);
                }
            }
        }
        InstrumentFixture.Builder b = InstrumentFixture.builder().catalog(TestModules.groups()).modules(modules.split(","));
        for (String p : props) {
            int eq = p.indexOf(" = ");
            b.prop(p.substring(PROP.length(), eq), p.substring(eq + 3));
        }
        try (InstrumentFixture f = b.start()) {
            assertEquals("config errors", 0, f.configErrors());
            ModuleCatalog.Entry first = null;
            for (ModuleCatalog.Entry e : TestModules.groups().entries()) {
                if (e.id().equals(modules.split(",")[0])) {
                    first = e;
                }
            }
            List<String> actual = ModuleSnapshot.lines(f, first);
            if (Boolean.parseBoolean(System.getProperty("modules.golden.update", "false"))) {
                List<String> out = new ArrayList<String>(props);
                out.addAll(actual);
                file.getParentFile().mkdirs();
                Files.write(file.toPath(), out, StandardCharsets.UTF_8);
            } else {
                assertTrue(file + " missing", file.isFile());
                Collections.sort(expected);
                assertEquals(case_(name, ModuleSnapshot.diff(expected, actual)), Collections.<String>emptyList(),
                    ModuleSnapshot.diff(expected, actual));
            }
            more.accept(f);
        }
    }

    private static String case_(String name, List<String> diff) {
        return name + " differs from its fixture file (- file, + now): " + diff;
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
