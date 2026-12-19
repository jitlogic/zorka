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
package com.jitlogic.zorka.instrument.apache;

import com.jitlogic.zorka.instrument.test.support.InstrumentFixture;
import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.net.ServerSocket;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** With {@code zabbix.active}, the web service Modules tag the Zabbix active agent metadata as their scripts did. */
public class WebServiceModulesUnitTest {

    private InstrumentFixture fixture;

    @After
    public void tearDown() {
        if (fixture != null) {
            fixture.close();
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @Test(timeout = 30000)
    public void modulesAddTheirTagsToZabbixActiveMetadata() throws Exception {
        fixture = InstrumentFixture.builder()
            .modules("soap", "rest", "apache/cxf", "apache/axis2", "libs/jersey")
            .prop("zabbix.active", "yes")
            .prop("zabbix.active.server.addr", "127.0.0.1:" + freePort())
            .start();

        String metadata = fixture.agent().getConfig().stringCfg("zabbix.active.metadata", "");
        for (String tag : new String[]{"SOAP", "REST", "CXF", "AXIS", "JERSEY"}) {
            assertTrue(tag + " missing in '" + metadata + "'", metadata.contains(tag));
        }
        assertEquals(0, fixture.configErrors());
    }

    @Test
    public void noTagsWithoutZabbixActive() {
        fixture = InstrumentFixture.builder()
            .modules("soap", "rest", "apache/cxf", "apache/axis2", "libs/jersey").start();

        String metadata = fixture.agent().getConfig().stringCfg("zabbix.active.metadata", "");
        for (String tag : new String[]{"SOAP", "REST", "CXF", "AXIS", "JERSEY"}) {
            assertFalse(tag + " in '" + metadata + "'", metadata.contains(tag));
        }
        assertEquals(0, fixture.configErrors());
    }
}
