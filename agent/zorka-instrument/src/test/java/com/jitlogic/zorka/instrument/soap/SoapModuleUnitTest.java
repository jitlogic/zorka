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
package com.jitlogic.zorka.instrument.soap;

import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.core.ZorkaCallback;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyInfo;
import com.jitlogic.zorka.instrument.rest.RestModule;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** {@code soap} and {@code rest}: the Zabbix Key {@code soap.discovery[type]} and the defaults of their keys. */
public class SoapModuleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close(); // also removes the zorka:* MBeans from the shared platform MBean server
        }
    }

    private String dispatch(String key) throws Exception {
        final Object[] ret = new Object[2];
        final CountDownLatch done = new CountDownLatch(1);
        fixture.agent().getZabbixKeyDispatcher().dispatch(key, new ZorkaCallback() {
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
        assertTrue("no answer", done.await(5, TimeUnit.SECONDS));
        if (ret[1] != null) {
            throw new AssertionError(key + ": " + ret[1], (Throwable) ret[1]);
        }
        return String.valueOf(ret[0]);
    }

    @Test
    public void discoveryKeyListsEntriesOfTheStatisticsMBean() throws Exception {
        // jvm registers the platform MBean server as "java", where the Module's statistics live
        fixture = InstrumentFixture.builder().modules("jvm", "soap").start();

        ZabbixKeyInfo info = fixture.agent().getZabbixKeyRegistry().lookup("soap.discovery");
        assertNotNull("no key soap.discovery", info);
        assertEquals("soap", info.owner());
        assertTrue(info.accepts(1));
        assertFalse(info.accepts(0));

        MethodCallStatistics svc = fixture.agent().getMBeanServerRegistry()
            .getOrRegister("java", "zorka:type=ZorkaStats,name=SOAP", "svc", new MethodCallStatistics(), "Svc");
        svc.getMethodCallStatistic("Hello.say");

        String json = dispatch("soap.discovery[\"svc\"]");
        assertTrue(json, json.contains("\"data\""));
        assertTrue(json, json.contains("\"{#OP}\":\"Hello.say\""));
    }

    @Test
    public void traceTimesDefaultToTheTracerMinimumTraceTime() {
        fixture = InstrumentFixture.builder().modules("soap", "rest")
            .prop("tracer.min.trace.time", "300").start();

        assertEquals(300, fixture.module(SoapModule.class).traceTime());
        assertEquals(300, fixture.module(RestModule.class).traceTime());
        assertEquals(0, fixture.configErrors());
    }

    @Test
    public void traceTimesCanBeSetPerKind() {
        fixture = InstrumentFixture.builder().modules("soap", "rest")
            .prop("tracer.min.trace.time", "300")
            .prop("soap.trace.time", "250")
            .prop("rest.trace.time", "40").start();

        assertEquals(250, fixture.module(SoapModule.class).traceTime());
        assertEquals(40, fixture.module(RestModule.class).traceTime());
    }

    @Test
    public void fetchXmlInFollowsFetchXmlUnlessSetItself() {
        fixture = InstrumentFixture.builder().modules("soap").prop("soap.fetch.xml", "no").start();
        assertFalse(fixture.module(SoapModule.class).fetchXmlIn());
        fixture.close();

        fixture = InstrumentFixture.builder().modules("soap")
            .prop("soap.fetch.xml", "no").prop("soap.fetch.xml.in", "yes").start();
        assertTrue(fixture.module(SoapModule.class).fetchXmlIn());
    }
}
