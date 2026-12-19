package com.jitlogic.zorka.instrument.ejb;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.core.spy.SpyLib;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** The {@code ejb.*} Zabbix Keys, with the requests of the bundled templates ({@code "stats","ALL"}). */
public class EjbModuleKeysUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private InstrumentFixture start(String mbean) {
        // jvm registers the platform MBean server as "java" (zorka.mbs.autoregister), where the stats live;
        // servers/jbossejb requires ejb and defines JBOSS_EJB3, which fills the stats
        InstrumentFixture.Builder b = InstrumentFixture.builder().tracer(false).modules("jvm", "servers/jbossejb");
        if (mbean != null) {
            b.prop("ejb.stats.mbean", mbean);
        }
        fixture = b.start();
        return fixture;
    }

    private void callEjb() throws Exception {
        Map<String, Object> rec = new HashMap<String, Object>();
        rec.put("MDESC", String.class.getMethod("length"));
        rec.put("ARGS", new Object[0]);
        rec.put("T", 2000000L);
        rec.put("T1", 1000000L);
        rec.put("T2", 3000000L);
        fixture.run("JBOSS_EJB3", rec, SpyLib.ON_ENTER, SpyLib.ON_RETURN, SpyLib.ON_SUBMIT);
    }

    @Test
    public void keysAreRegisteredWithTwoArguments() {
        start(null);
        for (String k : new String[]{"discovery", "calls", "errors", "peak", "threads", "avg5", "avg15"}) {
            ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup("ejb." + k);
            assertNotNull("ejb." + k + " in " + fixture.agent().getZabbixKeyRegistry().names(), info);
            assertEquals("ejb", info.owner());
            assertTrue("ejb." + k + " takes 2 arguments", info.accepts(2));
        }
    }

    @Test
    public void threadsIsANumberBeforeAnyCall() {
        start(null);
        assertEquals(0, ((Number) fixture.zabbix("ejb.threads[\"stats\",\"ALL\"]")).intValue());
        assertEquals(0, ((Number) fixture.zabbix("ejb.calls[\"stats\",\"ALL\"]")).intValue());
    }

    @Test
    public void averagesAndThreadsReadTheirTagNotAClassAndMethod() throws Exception {
        start(null);
        fixture.zabbix("ejb.avg5[\"stats\",\"ALL\"]"); // the first read of a rate only takes the baseline
        callEjb();

        Object avg5 = fixture.zabbix("ejb.avg5[\"stats\",\"ALL\"]");
        assertTrue("avg5 of ALL after a call: " + avg5, ((Number) avg5).doubleValue() > 0);
        Object none = fixture.zabbix("ejb.avg5[\"stats\",\"NONE\"]");
        assertTrue("avg5 of NONE: " + none, none == null || ((Number) none).doubleValue() == 0);
        assertTrue(fixture.zabbix("ejb.threads[\"stats\",\"ALL\"]") instanceof Number);
        assertEquals(1, ((Number) fixture.zabbix("ejb.calls[\"stats\",\"ALL\"]")).intValue());
        // METHOD and CLASS are set on enter, so the per-method statistic exists
        assertEquals(1, ((Number) fixture.zabbix("ejb.calls[\"byMethod\",\"java.lang.String.length\"]")).intValue());
    }

    @Test
    public void keysReadTheConfiguredMBean() throws Exception {
        start("zorka:type=ZorkaStats,name=EjbTest");
        callEjb();
        assertEquals(1, ((Number) fixture.zabbix("ejb.calls[\"stats\",\"ALL\"]")).intValue());
        assertTrue(java.lang.management.ManagementFactory.getPlatformMBeanServer()
            .isRegistered(new javax.management.ObjectName("zorka:type=ZorkaStats,name=EjbTest")));
    }
}
