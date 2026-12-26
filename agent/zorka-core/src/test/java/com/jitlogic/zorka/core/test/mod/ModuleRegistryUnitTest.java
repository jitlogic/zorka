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
import com.jitlogic.zorka.api.ModuleException;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.mod.ModuleListener;
import com.jitlogic.zorka.core.mod.ModuleManager;
import com.jitlogic.zorka.core.mod.ModuleRegistry;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.test.mod.support.TestModules;
import com.jitlogic.zorka.core.test.mod.support.TestModules.*;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.*;

public class ModuleRegistryUnitTest extends ZorkaFixture {

    public ModuleRegistryUnitTest() {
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

    private ModuleManager manager() {
        return agentInstance.getModuleManager();
    }

    /** Builds a new registry that creates the given {@code modules}. */
    private ModuleRegistry start(String modules) {
        configProperties.setProperty("modules", modules);
        manager().start();
        return manager().registry();
    }

    private static long configErrors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @Test
    public void createsModulesInOrderAndRequiredOnesDepthFirst() {
        ModuleRegistry r = start("c, a");
        assertEquals(Arrays.asList("c", "b", "a"), r.ids());
        assertEquals(Arrays.asList("create:c", "create:a", "create:b"), TestModules.events());
        ModA a = (ModA) r.get("a");
        assertSame(r.get("b"), a.b);
        List<String> slotIds = new ArrayList<String>();
        for (ModuleSlot s : r.slots()) {
            slotIds.add(s.id());
            assertSame(r.get(s.id()), s.module());
            assertSame(TestModules.CATALOG, s.catalog());
            assertEquals(s.id(), s.entry().id());
            assertEquals(s.id(), s.context().moduleId());
        }
        assertEquals(Arrays.asList("c", "b", "a"), slotIds);
    }

    @Test
    public void createAndRequireReturnTheSameInstance() {
        ModuleRegistry r = start("b");
        AgentModule b = r.get("b");
        assertNotNull(b);
        assertSame(b, r.create("b"));
        assertSame(b, r.require(ModB.class));
        assertEquals(Collections.singletonList("create:b"), TestModules.events());
    }

    @Test
    public void getDoesNotCreate() {
        ModuleRegistry r = start("");
        assertNull(r.get(ModC.class));
        assertNull(r.get("c"));
        assertEquals(Collections.emptyList(), r.ids());
        ModC c = r.require(ModC.class);
        assertSame(c, r.get(ModC.class));
        assertSame(c, r.get("c"));
    }

    @Test
    public void cycleFailsBothModulesWithPathInMessage() {
        long errors = configErrors();
        ModuleRegistry r = start("");
        try {
            r.create("cyc1");
            fail("expected ModuleException");
        } catch (ModuleException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("cyc1 -> cyc2 -> cyc1"));
        }
        assertEquals(errors + 2, configErrors());
        assertNull(r.get("cyc1"));
        assertNull(r.get("cyc2"));
        assertEquals(Collections.emptyList(), r.ids());
    }

    @Test
    public void failedModuleStaysFailedInRegistry() {
        long errors = configErrors();
        ModuleRegistry r = start("cyc2");
        assertEquals(errors + 2, configErrors());
        try {
            r.require(Cyc2.class);
            fail("expected ModuleException");
        } catch (ModuleException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("cyc2"));
        }
        assertEquals(errors + 2, configErrors());
    }

    @Test
    public void failedIdsAreNeitherThoseOfCreatedNorOfMissingModules() {
        ModuleRegistry r = start("cyc2,c");
        assertEquals(new HashSet<String>(Arrays.asList("cyc1", "cyc2")), r.failedIds());
        assertNull(r.get("b"));
        assertEquals(Collections.emptySet(), start("c").failedIds());
    }

    @Test
    public void constructorThrowingRuntimeExceptionIsNotRegistered() {
        assertConstructorFailure("fails/runtime");
    }

    @Test
    public void constructorThrowingLinkageErrorIsNotRegistered() {
        assertConstructorFailure("fails/ncdfe");
    }

    private void assertConstructorFailure(String id) {
        long errors = configErrors();
        ModuleRegistry r = start(id + ",c");
        assertEquals(errors + 1, configErrors());
        assertNull(r.get(id));
        assertEquals(Collections.singletonList("c"), r.ids());
        assertTrue(TestModules.events().contains("onStop:" + id));
        try {
            r.create(id);
            fail("expected ModuleException");
        } catch (ModuleException e) {
            // failed stays failed
        }
        assertEquals(errors + 1, configErrors());
    }

    @Test
    public void classNameMismatchFailsTheModule() {
        long errors = configErrors();
        ModuleRegistry r = start("mismatch");
        assertEquals(errors + 1, configErrors());
        assertNull(r.get("mismatch"));
        assertTrue(TestModules.events().contains("onStop2:mismatch"));
        assertFalse(TestModules.events().contains("stop:mismatch"));
    }

    @Test
    public void requireOfUnknownClassFailsTheRequirer() {
        long errors = configErrors();
        ModuleRegistry r = start("needs-unknown");
        assertEquals(errors + 1, configErrors());
        assertNull(r.get("needs-unknown"));
        try {
            r.require(NotInCatalog.class);
            fail("expected ModuleException");
        } catch (ModuleException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(NotInCatalog.class.getName()));
        }
    }

    @Test
    public void unknownIdInModulesIsCounted() {
        long errors = configErrors();
        ModuleRegistry r = start("nosuch, c");
        assertEquals(errors + 1, configErrors());
        assertEquals(Collections.singletonList("c"), r.ids());
        try {
            r.create("nosuch");
            fail("expected ModuleException");
        } catch (ModuleException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("nosuch"));
        }
        assertEquals(errors + 1, configErrors());
    }

    @Test
    public void duplicateIdAcrossCatalogsKeepsTheFirst() {
        long errors = configErrors();
        manager().setExtraCatalogs(() -> Collections.singletonList(TestModules.CATALOG2));
        ModuleRegistry r = start("b, d");
        assertEquals(errors + 1, configErrors());
        assertTrue(r.get("b") instanceof ModB);
        assertTrue(r.get("d") instanceof ModC);
        assertSame(TestModules.CATALOG, r.slots().get(0).catalog());
        assertSame(TestModules.CATALOG2, r.slots().get(1).catalog());
    }

    @Test
    public void extraCatalogsAreReadAtEachRegistryBuild() {
        ModuleRegistry r = start("");
        try {
            r.create("d");
            fail("expected ModuleException");
        } catch (ModuleException e) {
            // not known yet
        }
        manager().setExtraCatalogs(() -> Collections.singletonList(TestModules.CATALOG2));
        r = start("d");
        assertEquals(Collections.singletonList("d"), r.ids());
    }

    @Test
    public void stopRunsInReverseOrderWithStopActionsLifo() {
        ModuleRegistry r = start("c, a");
        TestModules.EVENTS.clear();
        r.stop();
        assertEquals(Arrays.asList(
                "stop:a", "onStop2:a", "onStop1:a",
                "stop:b", "onStop2:b", "onStop1:b",
                "stop:c", "onStop2:c", "onStop1:c"), TestModules.events());
        r.stop();
        assertEquals(9, TestModules.events().size());
    }

    @Test
    public void throwingStopDoesNotBlockOthers() {
        ModuleRegistry r = start("c, badstop, b");
        TestModules.EVENTS.clear();
        r.stop();
        assertEquals(Arrays.asList(
                "stop:b", "onStop2:b", "onStop1:b",
                "stop:badstop", "onStop2:badstop", "onStop1:badstop",
                "stop:c", "onStop2:c", "onStop1:c"), TestModules.events());
    }

    @Test
    public void createAfterStopThrows() {
        ModuleRegistry r = start("");
        r.stop();
        try {
            r.create("c");
            fail("expected ModuleException");
        } catch (ModuleException e) {
            // stopped
        }
        try {
            r.require(ModC.class);
            fail("expected ModuleException");
        } catch (ModuleException e) {
            // stopped
        }
    }

    @Test
    public void scheduledTaskIsCancelledByStop() {
        ModuleRegistry r = start("sched");
        Sched s = (Sched) r.get("sched");
        assertEquals(1, taskScheduler.getScheduled().size());
        taskScheduler.runCycle("*");
        assertTrue(TestModules.events().contains("run:sched"));
        assertFalse(s.task.isCancelled());
        r.stop();
        assertTrue(s.task.isCancelled());
        assertEquals(0, taskScheduler.getScheduled().size());
    }

    @Test
    public void scheduledTaskCancelledByHandle() {
        ModuleRegistry r = start("sched");
        Sched s = (Sched) r.get("sched");
        s.task.cancel();
        assertTrue(s.task.isCancelled());
        assertEquals(0, taskScheduler.getScheduled().size());
        r.stop();
        assertTrue(s.task.isCancelled());
    }

    @Test
    public void listenersSeeCreatedModulesAndStop() {
        final List<String> calls = new ArrayList<String>();
        final List<ModuleRegistry> stopped = new ArrayList<ModuleRegistry>();
        manager().addListener(new ModuleListener() {
            @Override
            public void created(String id, AgentModule module) {
                calls.add(id + ":" + module.getClass().getSimpleName());
            }

            @Override
            public void stopped(ModuleRegistry registry) {
                stopped.add(registry);
            }
        });
        ModuleRegistry r = start("a, fails/runtime");
        assertEquals(Arrays.asList("b:ModB", "a:ModA"), calls);
        stopped.clear(); // the registry built by the fixture stopped
        r.stop();
        assertEquals(Collections.singletonList(r), stopped);
    }

    @Test
    public void throwingListenerDoesNotFailTheModule() {
        long errors = configErrors();
        manager().addListener(new ModuleListener() {
            @Override
            public void created(String id, AgentModule module) {
                throw new IllegalStateException("listener fails");
            }

            @Override
            public void stopped(ModuleRegistry registry) {
                throw new IllegalStateException("listener fails");
            }
        });
        ModuleRegistry r = start("c");
        assertNotNull(r.get("c"));
        assertEquals(errors, configErrors());
        r.stop();
        assertTrue(TestModules.events().contains("stop:c"));
    }
}
