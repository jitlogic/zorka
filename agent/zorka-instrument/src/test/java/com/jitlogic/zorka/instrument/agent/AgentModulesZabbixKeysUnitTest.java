package com.jitlogic.zorka.instrument.agent;

import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.lang.management.ManagementFactory;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Zabbix Keys of the agent Modules resolve through the key registry and dispatcher, with the requests (and so the
 * argument counts) of the templates in {@code agent/zorka-dist/src/templates/}.
 */
public class AgentModulesZabbixKeysUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private void start(String modules, String... props) {
        InstrumentFixture.Builder b = InstrumentFixture.builder().modules(modules);
        for (int i = 0; i < props.length; i += 2) {
            b.prop(props[i], props[i + 1]);
        }
        fixture = b.start();
    }

    /** Answers a Zabbix request as the agent does; fails on an error. */
    private Object query(String request) throws Exception {
        final Object[] ret = new Object[2];
        final CountDownLatch done = new CountDownLatch(1);
        fixture.agent().getZabbixKeyDispatcher().dispatch(request, new ZorkaCallback() {
            @Override
            public void handleResult(Object rslt) {
                ret[0] = rslt;
                done.countDown();
            }

            @Override
            public void handleError(Throwable e) {
                ret[1] = e;
                done.countDown();
            }
        });
        assertTrue("no answer to " + request, done.await(5, TimeUnit.SECONDS));
        if (ret[1] != null) {
            throw new AssertionError(request + ": " + ret[1], (Throwable) ret[1]);
        }
        return ret[0];
    }

    private void assertKey(String owner, String name, int argc) {
        ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup(name);
        assertNotNull("no key " + name + " in " + fixture.agent().getZabbixKeyRegistry().names(), info);
        assertEquals(owner, info.owner());
        assertTrue(name + " does not accept " + argc + " arguments", info.accepts(argc));
    }

    @Test
    public void agentKeys() throws Exception {
        start("zabbix");
        assertKey("zabbix", "agent.ping", 0);
        assertKey("zabbix", "agent.version", 0);
        assertKey("zabbix", "agent.hostname", 0);
        assertEquals(1, query("agent.ping"));
        assertEquals(fixture.agent().getZorkaLib().version(), query("agent.version"));
        assertEquals("test", query("agent.hostname"));
    }

    @Test
    public void jvmUtilisationKeys() throws Exception {
        start("jvm");
        assertKey("jvm", "jvm.memutil", 1);
        assertKey("jvm", "jvm.heaputil", 1);
        assertKey("jvm", "jvm.fdutil", 0);

        String pool = ManagementFactory.getMemoryPoolMXBeans().get(0).getName();
        assertTrue(query("jvm.memutil[\"" + pool + "\"]") instanceof Double);
        assertNull(query("jvm.memutil[\"No Such Pool\"]"));
        Object heap = query("jvm.heaputil[\"HeapMemoryUsage\"]");
        assertTrue(String.valueOf(heap), heap instanceof Double && (Double) heap > 0.0);
        assertTrue(query("jvm.heaputil[\"NonHeapMemoryUsage\"]") instanceof Double);
        Object fd = query("jvm.fdutil[]");
        assertTrue(String.valueOf(fd), fd == null || fd instanceof Double); // null where the OS has no such counts
    }

    @Test
    public void threadMonitorKeysWithMonitor() throws Exception {
        start("jvm", "jvm.thread.monitor", "yes", "jvm.thread.monitor.interval", "50");
        for (String avg : new String[]{"avg1", "avg5", "avg15"}) {
            assertKey("jvm", "jvm.thread.monitor." + avg, 0);
            assertTrue(query("jvm.thread.monitor." + avg) instanceof Double);
        }
    }

    @Test
    public void threadMonitorKeysWithoutMonitorAreNull() throws Exception {
        start("jvm");
        for (String avg : new String[]{"avg1", "avg5", "avg15"}) {
            assertNull(query("jvm.thread.monitor." + avg));
        }
    }
}
