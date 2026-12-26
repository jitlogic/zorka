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

import com.jitlogic.zorka.api.ModuleConfig;
import com.jitlogic.zorka.api.ModuleLog;
import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.api.ModuleContext;
import com.jitlogic.zorka.core.mod.AgentConfigView;
import com.jitlogic.zorka.core.mod.ModuleContextImpl;
import com.jitlogic.zorka.core.mod.ModuleSlot;
import com.jitlogic.zorka.core.test.mod.support.TestModules;
import java.lang.management.ManagementFactory;
import com.jitlogic.zorka.core.mod.ModuleLogImpl;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.junit.Assert.*;

public class ModuleContextUnitTest extends ZorkaFixture {

    public ModuleContextUnitTest() {
        configProperties.setProperty("modules", "c");
        configProperties.setProperty("zabbix", "no");
        configProperties.setProperty("agent.attrs.env", "test");
        configProperties.setProperty("agent.attrs.dc.name", " dc1 ");
    }

    @Override
    protected List<ModuleCatalog> catalogs() {
        return Collections.singletonList(TestModules.CATALOG);
    }

    private ModuleContextImpl context(String id) {
        for (ModuleSlot s : agentInstance.getModuleManager().registry().slots()) {
            if (s.id().equals(id)) {
                return s.context();
            }
        }
        throw new AssertionError("no module " + id);
    }

    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;

    @Before
    public void swapTrapper() {
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain(); // a swap hands over what the old memory trapper held
    }

    @After
    public void restoreTrapper() {
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private List<MemoryTrapper.TrapperMessage> traps(String tag) {
        List<MemoryTrapper.TrapperMessage> rslt = new ArrayList<MemoryTrapper.TrapperMessage>();
        for (MemoryTrapper.TrapperMessage m : trapper.drain()) {
            if (tag.equals(m.getTag())) {
                rslt.add(m);
            }
        }
        return rslt;
    }

    private ModuleConfig view(String... kv) {
        for (int i = 0; i < kv.length; i += 2) {
            configProperties.setProperty(kv[i], kv[i + 1]);
        }
        return new AgentConfigView(config);
    }

    @Test
    public void configGettersReadValuesTrimmed() {
        ModuleConfig cfg = view("m.str", " abc ", "m.bool", "yes", "m.int", "42", "m.long", "1234567890123");
        assertTrue(cfg.has("m.str"));
        assertEquals("abc", cfg.string("m.str", "x"));
        assertTrue(cfg.bool("m.bool", false));
        assertEquals(42, cfg.intValue("m.int", 1));
        assertEquals(1234567890123L, cfg.longValue("m.long", 1L));
    }

    @Test
    public void configGettersGiveDefaultsForMissingKeys() {
        ModuleConfig cfg = view();
        assertFalse(cfg.has("m.none"));
        assertEquals("x", cfg.string("m.none", "x"));
        assertNull(cfg.string("m.none", null));
        assertTrue(cfg.bool("m.none", true));
        assertEquals(7, cfg.intValue("m.none", 7));
        assertEquals(8L, cfg.longValue("m.none", 8L));
        assertEquals(9L, cfg.kilo("m.none", 9L));
        assertEquals(Arrays.asList("a", "b"), cfg.list("m.none", "a", "b"));
        assertEquals(Collections.emptyList(), cfg.list("m.none"));
        assertEquals(Collections.emptySet(), cfg.set("m.none"));
        assertEquals(Collections.emptyMap(), cfg.map("m.none"));
    }

    @Test
    public void configMalformedNumberGivesDefault() {
        ModuleConfig cfg = view("m.int", "abc");
        assertEquals(5, cfg.intValue("m.int", 5));
        assertEquals(6L, cfg.longValue("m.int", 6L));
    }

    @Test
    public void configKiloMultiplies() {
        ModuleConfig cfg = view("m.k", "4k", "m.m", "2M", "m.g", "1g", "m.t", "1T", "m.n", "100");
        assertEquals(4096L, cfg.kilo("m.k", 0L));
        assertEquals(2097152L, cfg.kilo("m.m", 0L));
        assertEquals(1073741824L, cfg.kilo("m.g", 0L));
        assertEquals(1099511627776L, cfg.kilo("m.t", 0L));
        assertEquals(100L, cfg.kilo("m.n", 0L));
    }

    @Test
    public void configListAndSetSkipEmptyItems() {
        ModuleConfig cfg = view("m.list", " a, b ,,c,a ");
        assertEquals(Arrays.asList("a", "b", "c", "a"), cfg.list("m.list", "x"));
        assertEquals(new HashSet<String>(Arrays.asList("a", "b", "c")), cfg.set("m.list"));
    }

    @Test
    public void configMapByPrefix() {
        ModuleConfig cfg = view("m.map.a", "1", "m.map.b.c", " 2 ", "m.mapx", "3");
        Map<String, String> expected = new HashMap<String, String>();
        expected.put("a", "1");
        expected.put("b.c", "2");
        assertEquals(expected, cfg.map("m.map"));
    }

    @Test
    public void configReadsAtCallTime() {
        ModuleConfig cfg = view();
        assertEquals("d", cfg.string("m.late", "d"));
        configProperties.setProperty("m.late", "v");
        assertEquals("v", cfg.string("m.late", "d"));
    }

    @Test
    public void configMatcherIncludesExcludesAndRegex() {
        ModuleConfig cfg = view("m.inc", "a, ~b.*", "m.exc", "bad, ~bx.*");
        Predicate<String> m = cfg.matcher("m.inc", "m.exc");
        assertTrue(m.test("a"));
        assertTrue(m.test("b1"));
        assertFalse(m.test("bx1"));
        assertFalse(m.test("c"));
        assertFalse(m.test("bad"));
    }

    @Test
    public void configMatcherWithoutIncludesMatchesAllNotExcluded() {
        ModuleConfig cfg = view("m.exc", "bad");
        Predicate<String> m = cfg.matcher("m.inc", "m.exc");
        assertTrue(m.test("anything"));
        assertFalse(m.test("bad"));
    }

    @Test
    public void logTrapsWithTagFormatAndException() {
        ModuleLog log = new ModuleLogImpl("my/mod");
        RuntimeException ex = new RuntimeException("boom");
        log.info("hello {}", "world");
        log.warn("w");
        log.error("failed {}", 1, ex);
        List<MemoryTrapper.TrapperMessage> msgs = traps("my/mod");
        assertEquals(3, msgs.size());
        assertEquals(ZorkaLogLevel.INFO, msgs.get(0).getLogLevel());
        assertEquals("my/mod", msgs.get(0).getTag());
        assertEquals("hello world", msgs.get(0).getMsg());
        assertArrayEquals(new Object[0], msgs.get(0).getArgs());
        assertNull(msgs.get(0).getE());
        assertEquals(ZorkaLogLevel.WARN, msgs.get(1).getLogLevel());
        assertEquals(ZorkaLogLevel.ERROR, msgs.get(2).getLogLevel());
        assertSame(ex, msgs.get(2).getE());
        assertEquals("failed 1", msgs.get(2).getMsg());
        assertArrayEquals(new Object[0], msgs.get(2).getArgs());
    }

    @Test
    public void logDebugFollowsLogLevel() {
        ModuleLog log = new ModuleLogImpl("dbg/mod");
        configProperties.setProperty("log.com.jitlogic.zorka.mod.dbg", "DEBUG");
        ZorkaLoggerFactory.getInstance().configure(configProperties);
        assertTrue(log.isDebugEnabled());
        log.debug("d1");
        assertEquals(1, traps("dbg/mod").size());

        configProperties.setProperty("log.com.jitlogic.zorka.mod.dbg", "INFO");
        ZorkaLoggerFactory.getInstance().configure(configProperties);
        assertFalse(log.isDebugEnabled());
        log.debug("d2");
        assertEquals(0, traps("dbg/mod").size());
    }

    @Test
    public void agentAttrsHoldConfiguredAttrsAndProcessPidHostName() {
        Map<String, String> attrs = context("c").agentAttrs();
        String[] pidHost = ManagementFactory.getRuntimeMXBean().getName().split("@");
        Map<String, String> expected = new HashMap<String, String>();
        expected.put("env", "test");
        expected.put("dc.name", "dc1");
        expected.put("process.pid", pidHost[0]);
        expected.put("host.name", pidHost[1]);
        assertEquals(expected, attrs);
        assertFalse(attrs.containsKey("local.pid"));
        assertFalse(attrs.containsKey("local.host"));
    }

    @Test(expected = UnsupportedOperationException.class)
    public void agentAttrsAreReadOnly() {
        context("c").agentAttrs().put("x", "y");
    }

    @Test
    public void configuredProcessPidHostNameWin() {
        configProperties.setProperty("agent.attrs.process.pid", "123");
        configProperties.setProperty("agent.attrs.host.name", "h1");
        agentInstance.getModuleManager().start();
        Map<String, String> attrs = context("c").agentAttrs();
        assertEquals("123", attrs.get("process.pid"));
        assertEquals("h1", attrs.get("host.name"));
    }

    @Test
    public void agentAttrsHoldNothingOfZorkaAgentKeys() {
        configProperties.setProperty("agent.attrs.local.service", "shop");
        configProperties.setProperty("zorka.agent.region", "x");
        agentInstance.getModuleManager().start();
        Map<String, String> attrs = context("c").agentAttrs();
        String[] pidHost = ManagementFactory.getRuntimeMXBean().getName().split("@");
        Map<String, String> expected = new HashMap<String, String>();
        expected.put("env", "test");
        expected.put("dc.name", "dc1");
        expected.put("local.service", "shop");
        expected.put("process.pid", pidHost[0]);
        expected.put("host.name", pidHost[1]);
        assertEquals(expected, attrs);
    }

    @Test
    public void contextGivesAgentLibrariesAndInstance() {
        ModuleContextImpl ctx = context("c");
        assertEquals("c", ctx.moduleId());
        assertSame(agentInstance, ctx.agentInstance());
        // The Module's Spy is a facade over the agent's SpyLib that tags or guards its spy definitions.
        assertSame(ctx.spy(), ctx.spy());
        assertTrue(ctx.spy().instrument("x") instanceof com.jitlogic.zorka.core.spy.SpyDefinition);
        assertSame(agentInstance.getTracerLib(), ctx.tracer());
        assertSame(agentInstance.getJmxLib(), ctx.jmx());
        assertEquals("test", ctx.config().string("agent.attrs.env", null));
    }

    @Test
    public void contextLogIsTaggedWithModuleId() {
        ModuleContext ctx = context("c");
        ctx.log().warn("careful {}", 1);
        List<MemoryTrapper.TrapperMessage> msgs = traps("c");
        assertEquals(1, msgs.size());
        assertEquals("careful 1", msgs.get(0).getMsg());
    }

    @Test
    public void lateStopActionRunsAtOnceAfterStop() {
        ModuleContextImpl ctx = context("c");
        agentInstance.getModuleManager().registry().stop();
        TestModules.EVENTS.clear();
        ctx.onStop(() -> TestModules.event("late"));
        assertEquals(Collections.singletonList("late"), TestModules.events());
    }

    @Test
    public void dynIsTheSharedDynImpl() {
        assertSame(com.jitlogic.zorka.core.dyn.DynImpl.instance(), context("c").dyn());
    }
}
