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

import com.jitlogic.zorka.instrument.rest.RestModule;
import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import com.jitlogic.zorka.instrument.test.support.LogCapture;
import org.junit.After;
import org.junit.Test;

import org.slf4j.impl.ZorkaLogLevel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** {@code soap} and {@code rest}: the defaults of their keys and their obsolete statistics MBean keys. */
public class SoapModuleUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close(); // also removes the zorka:* MBeans from the shared platform MBean server
        }
    }

    @Test
    public void discoveryKeyIsGoneAndStatsMbeanKeysAreObsolete() {
        try (LogCapture log = LogCapture.start()) {
            fixture = InstrumentFixture.builder().modules("jvm", "soap", "rest")
                .prop("soap.stats.mbean", "zorka:type=ZorkaStats,name=SOAP")
                .prop("rest.stats.mbean", "zorka:type=ZorkaStats,name=REST").start();

            assertNull("no key soap.discovery", fixture.agent().getZabbixKeyRegistry().lookup("soap.discovery"));
            for (String key : new String[]{"soap.stats.mbean", "rest.stats.mbean"}) {
                int n = 0;
                for (String l : log.lines(ZorkaLogLevel.WARN)) {
                    if (l.contains("'" + key + "'") && l.contains("obsolete")) {
                        n++;
                    }
                }
                assertEquals(key, 1, n);
            }
        }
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
