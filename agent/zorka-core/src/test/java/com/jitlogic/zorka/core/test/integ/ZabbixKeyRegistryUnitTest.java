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

package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.api.ModuleCatalog;
import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.ext.Extension;
import com.jitlogic.zorka.core.ext.ExtensionManager;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyFunction;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestObjects;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.Assert.*;

public class ZabbixKeyRegistryUnitTest extends ZorkaFixture {

    private final ZabbixKeyRegistry registry = new ZabbixKeyRegistry();

    private static long errors() {
        return AgentDiagnostics.get(AgentDiagnostics.CONFIG_ERRORS);
    }

    @Test
    public void testScanFindsAnnotatedMethodsOnly() {
        long e0 = errors();
        registry.registerCore(new ZabbixKeyTestObjects.Sample());

        assertNull(registry.lookup("notAKey"));
        assertNotNull(registry.lookup("t.none"));
        assertEquals(new TreeSet<String>(Arrays.asList("t.bool", "t.boxed", "t.fail", "t.ints", "t.none", "t.null",
                "t.obj", "t.objs", "t.slow", "t.str", "t.strs", "t.two")), registry.names());
        assertEquals(e0, errors());
    }

    @Test
    public void testArgumentCounts() {
        registry.registerCore(new ZabbixKeyTestObjects.Sample());

        ZabbixKeyInfo none = registry.lookup("t.none");
        assertEquals("t.none", none.name());
        assertEquals("core", none.owner());
        assertEquals(0, none.minArgs());
        assertEquals(0, none.maxArgs());
        assertTrue(none.accepts(0));
        assertFalse(none.accepts(1));

        ZabbixKeyInfo two = registry.lookup("t.two");
        assertEquals(2, two.minArgs());
        assertEquals(2, two.maxArgs());
        assertFalse(two.accepts(1));
        assertTrue(two.accepts(2));
        assertFalse(two.accepts(3));

        ZabbixKeyInfo strs = registry.lookup("t.strs");
        assertEquals(1, strs.minArgs());
        assertEquals(-1, strs.maxArgs());
        assertFalse(strs.accepts(0));
        assertTrue(strs.accepts(1));
        assertTrue(strs.accepts(10));

        ZabbixKeyInfo objs = registry.lookup("t.objs");
        assertEquals(0, objs.minArgs());
        assertEquals(-1, objs.maxArgs());
        assertTrue(objs.accepts(0));
    }

    @Test
    public void testRejectedMethodsCountAsConfigErrors() {
        long e0 = errors();
        registry.registerCore(new ZabbixKeyTestObjects.Bad());

        assertEquals(new TreeSet<String>(Arrays.asList("good")), registry.names());
        // package-private, static, void, List parameter, array parameter of a non-varargs method, duplicated name
        assertEquals(e0 + 6, errors());
    }

    @Test
    public void testDuplicateNameKeepsExistingEntry() {
        registry.registerCore(new ZabbixKeyTestObjects.Sample());
        long e0 = errors();
        registry.registerModule("m", new ZabbixKeyTestObjects.Clash());

        assertEquals(e0 + 1, errors());
        assertEquals("core", registry.lookup("t.none").owner());
        assertEquals("none", invoke("t.none"));
    }

    @Test
    public void testOverriddenMethodIsRegisteredOnceFromSubclass() {
        long e0 = errors();
        registry.registerCore(new ZabbixKeyTestObjects.Sub());

        assertEquals(e0, errors());
        assertEquals("sub-none", invoke("t.none"));
        assertNotNull(registry.lookup("t.extra"));
        assertNotNull(registry.lookup("t.str"));
    }

    @Test
    public void testPublicMethodOfNonPublicClassIsCallable() {
        registry.registerCore(ZabbixKeyTestObjects.hidden());
        assertEquals("hidden", invoke("hidden.key"));
    }

    @Test
    public void testDropModuleKeysKeepsCoreKeys() {
        registry.registerCore(new ZabbixKeyTestObjects.Bad());
        registry.registerModule("m1", new ZabbixKeyTestObjects.Sample());
        assertEquals("m1", registry.lookup("t.str").owner());

        registry.dropModuleKeys();

        assertNull(registry.lookup("t.str"));
        assertEquals(new TreeSet<String>(Arrays.asList("good")), registry.names());
    }

    @Test
    public void testAgentInstanceRegistersCoreKeys() {
        ZabbixKeyRegistry r = agentInstance.getZabbixKeyRegistry();
        assertEquals(new TreeSet<String>(Arrays.asList("perfmon.threadRankCpu", "perfmon.threadRankName",
                "zabbix.advertise", "zabbix.discovery", "zorka.extensions", "zorka.jmx", "zorka.rate", "zorka.reload",
                "zorka.version")),
                r.names());
        assertEquals("core", r.lookup("zorka.version").owner());
        assertEquals(0, r.lookup("zorka.version").maxArgs());
        assertEquals(-1, r.lookup("zorka.jmx").maxArgs());
        assertEquals(2, r.lookup("perfmon.threadRankCpu").minArgs());
        assertEquals(2, r.lookup("zabbix.discovery").minArgs());
        assertEquals(-1, r.lookup("zabbix.discovery").maxArgs());
        assertSame(r, agentInstance.getZabbixKeyRegistry());
    }

    // Non-annotation keys (functions)

    private static Extension extension(String id) {
        Properties props = ZorkaConfig.defaultProperties(AgentConfig.DEFAULT_CONF_PATH);
        props.setProperty("zorka.home.dir", System.getProperty("java.io.tmpdir"));
        return new ExtensionManager(new AgentConfig(props)).attach(id, "0.1", ModuleCatalog.of());
    }

    private static final ZabbixKeyFunction JOIN = new ZabbixKeyFunction() {
        @Override
        public Object get(String... args) {
            return "join:" + Arrays.asList(args);
        }
    };

    private static ZabbixKeyFunction constant(final String value) {
        return new ZabbixKeyFunction() {
            @Override
            public Object get(String... args) {
                return value;
            }
        };
    }

    /** Dispatches a request through the dispatcher the agent uses and returns the result or the error. */
    private Object dispatch(String request) {
        ExecutorService main = Executors.newSingleThreadExecutor();
        try {
            final List<Object> out = new ArrayList<Object>();
            new ZabbixKeyDispatcher(registry, null, Runnable::run, main, 1000).dispatch(request, new ZorkaCallback() {
                @Override
                public void handleResult(Object rslt) {
                    out.add(rslt);
                }

                @Override
                public void handleError(Throwable e) {
                    out.add(e);
                }
            });
            assertEquals(1, out.size());
            return out.get(0);
        } finally {
            main.shutdownNow();
        }
    }

    @Test
    public void testFunctionKeyAnswersThroughDispatcherWithItsArgumentLimit() {
        long e0 = errors();
        ZabbixKeyInfo info = registry.register(null, "metric m", "f.calls", JOIN, 2);

        assertSame(info, registry.lookup("f.calls"));
        assertEquals("metric m", info.owner());
        assertNull(info.extension());
        assertEquals(0, info.minArgs());
        assertEquals(2, info.maxArgs());
        assertEquals("join:[]", dispatch("f.calls"));
        assertEquals("join:[/a]", dispatch("f.calls[/a]"));
        assertEquals("join:[, GET]", dispatch("f.calls[,GET]"));
        Object tooMany = dispatch("f.calls[a,b,c]");
        assertTrue(tooMany instanceof Exception);
        assertEquals("wrong number of arguments", ((Exception) tooMany).getMessage());
        assertEquals(e0, errors());

        registry.register(null, "metric m", "f.discovery", JOIN, -1);
        assertEquals(-1, registry.lookup("f.discovery").maxArgs());
        assertEquals("join:[a, b, c]", dispatch("f.discovery[a,b,c]"));
    }

    @Test
    public void testExtensionFunctionKeyWithoutPrefixIsRefused() {
        Extension ext = extension("fx");
        long e0 = errors();

        assertNull(registry.register(ext, "metric m", "other.calls", JOIN, 0));

        assertNull(registry.lookup("other.calls"));
        assertEquals(e0 + 1, errors());
        assertEquals(1, ext.configErrors());

        ZabbixKeyInfo ok = registry.register(ext, "metric m", "fx.calls", JOIN, 0);
        assertNotNull(ok);
        assertSame(ext, ok.extension());
        assertEquals(e0 + 1, errors());
    }

    @Test
    public void testCheckPrefix() {
        Extension ext = extension("fx");
        long e0 = errors();

        assertTrue(registry.checkPrefix(null, "metric m", "any.family"));
        assertTrue(registry.checkPrefix(ext, "metric m", "fx.family"));
        assertEquals(e0, errors());

        assertFalse(registry.checkPrefix(ext, "metric m", "fxfamily"));
        assertEquals(e0 + 1, errors());
        assertEquals(1, ext.configErrors());
    }

    @Test
    public void testBuiltinFunctionKeyReplacesExtensionKey() {
        Extension ext = extension("fx");
        ZabbixKeyInfo extKey = registry.register(ext, "metric e", "fx.calls", constant("ext"), 0);
        long e0 = errors();

        ZabbixKeyInfo builtin = registry.register(null, "metric b", "fx.calls", constant("builtin"), 0);

        assertSame(builtin, registry.lookup("fx.calls"));
        assertEquals("builtin", dispatch("fx.calls"));
        assertEquals(e0 + 1, errors());
        assertEquals("charged to the extension that lost the key", 1, ext.configErrors());

        assertFalse("the replaced key no longer owns the name", registry.remove(extKey));
        assertSame(builtin, registry.lookup("fx.calls"));
    }

    @Test
    public void testExtensionFunctionKeyCannotTakeBuiltinKey() {
        Extension ext = extension("fx");
        registry.registerModule("builtin", new BuiltinFx());
        long e0 = errors();

        assertNull(registry.register(ext, "metric e", "fx.calls", constant("ext"), 0));

        assertEquals("builtin", dispatch("fx.calls"));
        assertEquals(e0 + 1, errors());
        assertEquals(1, ext.configErrors());
    }

    @Test
    public void testAnnotatedBuiltinKeyReplacesExtensionFunctionKey() {
        Extension ext = extension("fx");
        registry.register(ext, "metric e", "fx.calls", constant("ext"), 0);
        long e0 = errors();

        registry.registerModule("builtin", new BuiltinFx());

        assertEquals("builtin", dispatch("fx.calls"));
        assertEquals(e0 + 1, errors());
        assertEquals(1, ext.configErrors());
    }

    @Test
    public void testFunctionKeyCannotTakeCoreKey() {
        registry.registerCore(new ZabbixKeyTestObjects.Sample());
        long e0 = errors();

        assertNull(registry.register(null, "metric m", "t.none", constant("mine"), 0));

        assertEquals("none", dispatch("t.none"));
        assertEquals(e0 + 1, errors());
    }

    @Test
    public void testRemoveTakesOnlyItsOwnEntry() {
        ZabbixKeyInfo a = registry.register(null, "metric a", "f.a", constant("a"), 0);
        registry.register(null, "metric b", "f.b", constant("b"), 0);

        assertTrue(registry.remove(a));
        assertNull(registry.lookup("f.a"));
        assertFalse(registry.remove(a));
        assertNotNull(registry.lookup("f.b"));

        ZabbixKeyInfo again = registry.register(null, "metric a", "f.a", constant("a2"), 0);
        assertFalse("a stale info does not remove a newer key of the same name", registry.remove(a));
        assertSame(again, registry.lookup("f.a"));
    }

    @Test
    public void testDropModuleKeysDropsFunctionKeys() {
        registry.registerCore(new ZabbixKeyTestObjects.Bad());
        registry.register(null, "metric a", "f.a", constant("a"), 0);

        registry.dropModuleKeys();

        assertEquals(new TreeSet<String>(Arrays.asList("good")), registry.names());
    }

    public static class BuiltinFx {
        @com.jitlogic.zorka.api.ZabbixKey("fx.calls")
        public String calls() {
            return "builtin";
        }
    }

    private Object invoke(String key) {
        try {
            return registry.lookup(key).invoke(new Object[0]);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
