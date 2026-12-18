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

import com.jitlogic.zorka.api.AgentModule;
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

import static org.junit.Assert.*;

public class ModuleLifecycleUnitTest extends ZorkaFixture {

    public ModuleLifecycleUnitTest() {
        configProperties.setProperty("modules", "c, a, nosuch");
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

    @Test
    public void startCreatesModulesInRegistryMode() {
        assertTrue(agentInstance.getModuleManager().isEnabled());
        assertEquals(Arrays.asList("c", "b", "a"), agentInstance.getModuleManager().registry().ids());
        assertTrue(agentInstance.getZorkaAgent().isInitialized());
        assertTrue(agentInstance.getZorkaAgent().getLoadedScripts().isEmpty());
    }

    @Test
    public void shutdownStopsModules() {
        ModuleRegistry r = agentInstance.getModuleManager().registry();
        agentInstance.shutdown();
        assertTrue(r.isStopped());
        assertNull(agentInstance.getModuleManager().registry());
        assertEquals(Arrays.asList(
                "stop:a", "onStop2:a", "onStop1:a",
                "stop:b", "onStop2:b", "onStop1:b",
                "stop:c", "onStop2:c", "onStop1:c"), TestModules.events());
    }

    @Test
    public void reloadStopsOldModulesCreatesNewOnesAndResetsConfigErrors() {
        ModuleRegistry old = agentInstance.getModuleManager().registry();
        AgentModule oldC = old.get("c");
        assertTrue(AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS) > 0);

        configProperties.setProperty("modules", "c");
        agentInstance.reload();

        assertTrue(old.isStopped());
        assertTrue(TestModules.events().contains("stop:a"));
        ModuleRegistry r = agentInstance.getModuleManager().registry();
        assertNotSame(old, r);
        assertEquals(Collections.singletonList("c"), r.ids());
        assertNotSame(oldC, r.get("c"));
        assertEquals(0, AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS));
    }

    @Test
    public void withoutModulesKeyRegistryModeIsOff() {
        ModuleRegistry old = agentInstance.getModuleManager().registry();
        configProperties.remove("modules");
        agentInstance.reload();
        assertTrue(old.isStopped());
        assertFalse(agentInstance.getModuleManager().isEnabled());
        assertNull(agentInstance.getModuleManager().registry());
    }

    @Test
    public void reloadProbesLoadedClasses() {
        configProperties.setProperty("auto." + TestModules.class.getName(), "trig2");
        spyRetransformer.setAllLoadedClasses(String.class, TestModules.class);
        agentInstance.reload();
        assertNotNull(agentInstance.getModuleManager().registry().get("trig2"));
    }
}
