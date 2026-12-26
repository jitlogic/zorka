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
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.test.mod;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.test.mod.support.TestModules;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture.TCLASS1;
import static com.jitlogic.zorka.core.test.support.BytecodeInstrumentationFixture.TPROBE1;
import static com.jitlogic.zorka.core.test.support.CoreTestUtil.instantiate;
import static org.junit.Assert.*;

public class ModuleTriggerUnitTest extends ZorkaFixture {

    public ModuleTriggerUnitTest() {
        configProperties.setProperty("modules", "");
        configProperties.setProperty("zabbix", "no");
    }

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(TestModules.CATALOG);
    }

    @Before
    public void clearEvents() {
        TestModules.EVENTS.clear();
    }

    private ModuleRegistry registry() {
        return agentInstance.getModuleManager().registry();
    }

    /** Rebuilds the registry after a configuration change. */
    private ModuleRegistry rebuild() {
        agentInstance.getModuleManager().start();
        return registry();
    }

    private void load(String className) throws Exception {
        instantiate(agentInstance.getClassTransformer(), className);
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @Test
    public void catalogTriggerCreatesModuleOnMatchingClassLoad() throws Exception {
        load(TCLASS1);
        assertNull(registry().get("trig"));
        load(TPROBE1);
        assertNotNull(registry().get("trig"));
    }

    @Test
    public void triggerFiresOnce() throws Exception {
        load(TPROBE1);
        load(TPROBE1);
        assertEquals(Collections.singletonList("create:trig"), TestModules.events());
    }

    @Test
    public void autoRuleAddsPrefix() throws Exception {
        configProperties.setProperty("auto.com.jitlogic.zorka.core.test.spy.probe.TestProbe", "c");
        rebuild();
        load(TPROBE1);
        assertEquals(Arrays.asList("trig", "c"), registry().ids());
    }

    @Test
    public void autoRuleOverridesCatalogTrigger() throws Exception {
        configProperties.setProperty("auto." + TestModules.PROBE_PREFIX, " trig2 ");
        rebuild();
        load(TPROBE1);
        assertNull(registry().get("trig"));
        assertNotNull(registry().get("trig2"));
    }

    @Test
    public void unknownIdInAutoRuleIsCountedAndIgnored() throws Exception {
        long errors = configErrors();
        configProperties.setProperty("auto.com.jitlogic.zorka.core.test.spy", "nosuch");
        rebuild();
        assertEquals(errors + 1, configErrors());
        load(TPROBE1);
        assertEquals(Collections.singletonList("trig"), registry().ids());
        assertEquals(errors + 1, configErrors());
    }

    @Test
    public void modulesAutoOffDisablesTriggers() throws Exception {
        configProperties.setProperty("modules.auto", "no");
        rebuild();
        load(TPROBE1);
        assertEquals(Collections.emptyList(), registry().ids());
    }

    @Test
    public void nestedTriggerRequiringOuterModuleIsCreatedAfterIt() throws Exception {
        long errors = configErrors();
        registry().create("nest/outer");
        assertEquals(Arrays.asList("nest/outer", "nest/inner", "nest/free"), registry().ids());
        assertEquals(errors, configErrors());
        TestModules.NestInner inner = (TestModules.NestInner) registry().get("nest/inner");
        assertSame(registry().get("nest/outer"), inner.outer);
    }

    @Test
    public void nestedTriggerFromTriggeredModuleIsCreatedAfterIt() throws Exception {
        long errors = configErrors();
        registry().probe("com.example.nest.outer.X");
        assertEquals(Arrays.asList("nest/outer", "nest/inner", "nest/free"), registry().ids());
        assertEquals(errors, configErrors());
        TestModules.NestInner inner = (TestModules.NestInner) registry().get("nest/inner");
        assertSame(registry().get("nest/outer"), inner.outer);
    }

    @Test
    public void queuedTriggerIsPrunedOnceCreated() throws Exception {
        long errors = configErrors();
        registry().create("nest/outer");
        TestModules.EVENTS.clear();
        registry().probe("com.example.nest.inner.Y");
        assertEquals(Collections.emptyList(), TestModules.events());
        assertEquals(3, registry().ids().size());
        assertEquals(errors, configErrors());
    }

    @Test
    public void triggeredRealCycleStillFailsAsCycle() throws Exception {
        long errors = configErrors();
        configProperties.setProperty("auto.com.example.cyc.", "cyc1");
        rebuild();
        registry().probe("com.example.cyc.X");
        assertEquals(errors + 2, configErrors());
        assertNull(registry().get("cyc1"));
        assertNull(registry().get("cyc2"));
    }

    @Test
    public void replayCreatesTheModulesTriggeredByLoadedClasses() throws Exception {
        agentInstance.getModuleManager().replayTriggers(new Class<?>[] {String.class, getClass()});
        assertEquals(Collections.emptyList(), registry().ids());

        agentInstance.getModuleManager().replayTriggers(new Class<?>[] {String.class, Class.forName(TPROBE1)});
        assertEquals(Collections.singletonList("trig"), registry().ids());
    }

    @Test
    public void replayWithModulesAutoOffCreatesNothing() throws Exception {
        configProperties.setProperty("modules.auto", "no");
        rebuild();
        agentInstance.getModuleManager().replayTriggers(new Class<?>[] {Class.forName(TPROBE1)});
        assertEquals(Collections.emptyList(), registry().ids());
    }
}
