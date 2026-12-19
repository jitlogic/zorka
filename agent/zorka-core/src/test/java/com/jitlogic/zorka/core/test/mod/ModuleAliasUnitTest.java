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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.core.test.mod;

import com.jitlogic.zorka.api.AgentModule;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.mod.ModuleListener;
import com.jitlogic.zorka.core.mod.ModuleManager;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.test.mod.support.TestModules;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.jitlogic.zorka.api.ModuleCatalog.entry;
import static com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture.TPROBE1;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static org.junit.Assert.*;

/** Module aliases (old id to new id) in catalogs and the obsolete configuration keys of {@code ModuleConfig}. */
public class ModuleAliasUnitTest extends ZorkaFixture {

    /** Calls {@code obsolete("fx.gone", ...)}. */
    public static class ObsoleteA extends AgentModule {
        public ObsoleteA(ModuleContext ctx) {
            super(ctx);
            ctx.config().obsolete("fx.gone", "use fx.here");
        }
    }

    /** Calls {@code obsolete("fx.gone", ...)} too, and another key. */
    public static class ObsoleteB extends AgentModule {
        public ObsoleteB(ModuleContext ctx) {
            super(ctx);
            ctx.config().obsolete("fx.gone", "use fx.here");
            ctx.config().obsolete("fx.gone2", "nothing replaces it");
        }
    }

    private static ModuleCatalog.Entry newModule() {
        return entry("fx/new", TestModules.ModC.class.getName(), ctx -> new TestModules.ModC(ctx),
                TestModules.PROBE_PREFIX);
    }

    private static ModuleCatalog.Entry otherModule() {
        return entry("fx/other", TestModules.ModB.class.getName(), ctx -> new TestModules.ModB(ctx));
    }

    private static final ModuleCatalog FX = ModuleCatalog.of(newModule(), otherModule())
            .withAlias("fx/old", "fx/new");

    private static final ModuleCatalog OBSOLETE = ModuleCatalog.of(
            entry("obs/a", ObsoleteA.class.getName(), ctx -> new ObsoleteA(ctx)),
            entry("obs/b", ObsoleteB.class.getName(), ctx -> new ObsoleteB(ctx)));

    public ModuleAliasUnitTest() {
        configProperties.setProperty("modules", "");
        configProperties.setProperty("zabbix", "no");
    }

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Arrays.asList(FX, OBSOLETE);
    }

    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;

    @Before
    public void swapTrapper() {
        TestModules.EVENTS.clear();
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
    }

    @After
    public void restoreTrapper() {
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private int warnings(String text) {
        int n = 0;
        for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
            if (m.getLogLevel() == ZorkaLogLevel.WARN && m.getMsg() != null && m.getMsg().contains(text)) {
                n++;
            }
        }
        return n;
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    private ModuleManager manager() {
        return agentInstance.getModuleManager();
    }

    private ModuleRegistry start(String modules) {
        configProperties.setProperty("modules", modules);
        manager().start();
        return manager().registry();
    }

    private ModuleRegistry registryOf(ModuleCatalog... catalogs) {
        return new ModuleRegistry(agentInstance, Arrays.asList(catalogs), new ArrayList<ModuleListener>());
    }

    @Test
    public void oldIdInModulesCreatesNewModuleWithOneWarning() {
        ModuleRegistry r = start("fx/old");

        assertEquals(Collections.singletonList("fx/new"), r.ids());
        assertEquals(1, warnings("Module id 'fx/old' is obsolete, using 'fx/new'"));
    }

    @Test
    public void oldAndNewIdsInModulesCreateTheModuleOnceWithOneWarning() {
        ModuleRegistry r = start("fx/old, fx/new, fx/old");

        assertEquals(Collections.singletonList("fx/new"), r.ids());
        assertEquals(Collections.singletonList("create:fx/new"), TestModules.events());
        assertEquals(1, warnings("Module id 'fx/old' is obsolete"));
    }

    @Test
    public void oldIdInAutoRuleCreatesNewModuleWhenTheTriggerFires() throws Exception {
        configProperties.setProperty("auto.com.jitlogic.zorka.core.test.spy.probe.TestProbe", "fx/old");
        ModuleRegistry r = start("");
        assertNull(r.get("fx/new"));

        instantiate(agentInstance.getClassTransformer(), TPROBE1);

        assertNotNull(r.get("fx/new"));
        assertEquals(1, warnings("Module id 'fx/old' is obsolete, using 'fx/new'"));
    }

    @Test
    public void createAndEntryStayExact() {
        ModuleRegistry r = start("");

        assertNull(r.entry("fx/old"));
        try {
            r.create("fx/old");
            fail("create takes real ids only");
        } catch (ModuleException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Unknown module"));
        }
        assertEquals("fx/new", r.resolve("fx/old"));
        assertEquals("fx/new", r.resolve("fx/new"));
        assertEquals("anything", r.resolve("anything"));
    }

    private void assertRejected(ModuleCatalog bad, String oldId) {
        long errors = configErrors();
        ModuleRegistry r = registryOf(FX, bad);

        assertEquals(oldId, 1, configErrors() - errors);
        assertEquals("alias of a rejected pair is not resolved", oldId.equals("fx/old") ? "fx/new" : oldId,
                r.resolve(oldId));
    }

    @Test
    public void aliasWhoseOldIdIsAModuleIdIsIgnoredWithOneConfigError() {
        assertRejected(ModuleCatalog.of(entry("fx/third", TestModules.ModC.class.getName(),
                ctx -> new TestModules.ModC(ctx))).withAlias("fx/other", "fx/third"), "fx/other");
    }

    @Test
    public void secondAliasOfAnOldIdIsIgnoredAndTheFirstCatalogWins() {
        assertRejected(ModuleCatalog.of(entry("fx/third", TestModules.ModC.class.getName(),
                ctx -> new TestModules.ModC(ctx))).withAlias("fx/old", "fx/third"), "fx/old");
    }

    @Test
    public void aliasWithMalformedOldIdIsIgnoredWithOneConfigError() {
        assertRejected(ModuleCatalog.of().withAlias("Bad Id", "fx/new"), "Bad Id");
    }

    @Test
    public void aliasToUnknownModuleIdIsIgnoredWithOneConfigError() {
        assertRejected(ModuleCatalog.of().withAlias("fx/gone", "nosuch"), "fx/gone");
    }

    @Test
    public void aliasToAnAliasIsIgnoredWithOneConfigError() {
        assertRejected(ModuleCatalog.of().withAlias("fx/chain", "fx/old"), "fx/chain");
    }

    @Test
    public void withAliasKeepsEntriesAndAliasesAndRefusesNullIds() {
        ModuleCatalog c = FX.withAlias("fx/older", "fx/other");

        assertEquals(FX.entries(), c.entries());
        assertEquals("fx/new", c.aliases().get("fx/old"));
        assertEquals("fx/other", c.aliases().get("fx/older"));
        assertEquals("the original catalog is unchanged", 1, FX.aliases().size());
        assertTrue(ModuleCatalog.of(newModule()).aliases().isEmpty());
        try {
            FX.withAlias(null, "fx/new");
            fail("null old id");
        } catch (IllegalArgumentException e) {
            // expected
        }
        try {
            FX.withAlias("fx/x", null);
            fail("null new id");
        } catch (IllegalArgumentException e) {
            // expected
        }
    }

    @Test
    public void obsoleteKeyIsWarnedOncePerRegistryHoweverManyModulesDeclareIt() {
        configProperties.setProperty("fx.gone", "yes");
        ModuleRegistry r = start("obs/a, obs/b");

        assertEquals(2, r.ids().size());
        assertEquals(1, warnings("Configuration key 'fx.gone' is obsolete and ignored: use fx.here"));
        assertEquals("fx.gone2 is not set", 0, warnings("fx.gone2"));

        trapper.drain();
        start("obs/a, obs/b");
        assertEquals("a reload warns again", 1,
                warnings("Configuration key 'fx.gone' is obsolete and ignored: use fx.here"));
    }

    @Test
    public void obsoleteKeyWithBlankValueIsWarnedAndIsNotAConfigError() {
        configProperties.setProperty("fx.gone2", "  ");
        long errors = configErrors();

        start("obs/b");

        assertEquals(1, warnings("Configuration key 'fx.gone2' is obsolete and ignored: nothing replaces it"));
        assertEquals(errors, configErrors());
    }

    @Test
    public void unsetObsoleteKeyIsNotWarned() {
        start("obs/a, obs/b");

        assertEquals(0, warnings("obsolete"));
    }
}
