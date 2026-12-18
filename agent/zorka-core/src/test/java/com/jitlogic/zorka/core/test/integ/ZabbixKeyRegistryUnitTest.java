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

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyRegistry;
import com.jitlogic.zorka.core.test.integ.support.ZabbixKeyTestObjects;
import com.jitlogic.zorka.core.test.support.ZorkaFixture;
import org.junit.Test;

import java.util.Arrays;
import java.util.TreeSet;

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

    private Object invoke(String key) {
        try {
            return registry.lookup(key).invoke(new Object[0]);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
