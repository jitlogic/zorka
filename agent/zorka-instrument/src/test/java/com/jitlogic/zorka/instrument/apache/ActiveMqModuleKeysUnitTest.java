package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

/** The {@code activemq.health} Zabbix Key. */
public class ActiveMqModuleKeysUnitTest {

    private InstrumentFixture fixture;

    @Before
    public void setUp() {
        fixture = InstrumentFixture.builder().tracer(false).modules("jvm", "apache/activemq").start();
    }

    @After
    public void tearDown() {
        fixture.close();
    }

    @Test
    public void healthIsRegisteredWithOneArgument() {
        ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup("activemq.health");
        assertNotNull(fixture.agent().getZabbixKeyRegistry().names().toString(), info);
        assertEquals("apache/activemq", info.owner());
        assertTrue(info.accepts(1));
        assertFalse(info.accepts(2));
    }

    @Test
    public void healthIsTwoWithoutABroker() {
        assertEquals(2, ((Number) fixture.zabbix("activemq.health[\"nobroker\"]")).intValue());
    }
}
