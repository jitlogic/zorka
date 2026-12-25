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

package com.jitlogic.zorka.core.integ;

import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.junit.Before;
import org.junit.Test;

import java.net.InetAddress;
import java.util.Collections;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Allowed server addresses of TcpService are rebuilt on every setup() (reload). IP literals only: no DNS, no sockets.
 */
public class TcpServiceAllowedAddrsUnitTest {

    private ZorkaConfig config;
    private TcpService service;

    @Before
    public void setUp() {
        Properties props = new Properties();
        props.setProperty("zabbix.server.addr", "127.0.0.1");
        config = new ZorkaConfig(props);
        service = new TcpService(config, null, null, "zabbix", "127.0.0.1", 10055, 10000);
    }

    private static InetAddress ip(String literal) throws Exception {
        return InetAddress.getByName(literal);
    }

    @Test
    public void reloadDropsRemovedAddress() throws Exception {
        service.setup();
        assertTrue(service.allowedAddr(ip("127.0.0.1")));

        config.setCfg("zabbix.server.addr", "127.0.0.2");
        service.setup();

        assertFalse("address removed from the setting must be refused after reload", service.allowedAddr(ip("127.0.0.1")));
        assertTrue(service.allowedAddr(ip("127.0.0.2")));
    }

    @Test
    public void repeatedSetupDoesNotGrowList() throws Exception {
        service.setup();
        service.setup();

        assertEquals(Collections.singletonList(ip("127.0.0.1")), service.allowedAddrs());
    }

    @Test
    public void listOfSeveralAddresses() throws Exception {
        config.setCfg("zabbix.server.addr", "127.0.0.1, 127.0.0.3");
        service.setup();

        assertTrue(service.allowedAddr(ip("127.0.0.1")));
        assertTrue(service.allowedAddr(ip("127.0.0.3")));
        assertFalse(service.allowedAddr(ip("127.0.0.2")));
    }

    @Test
    public void nothingAllowedBeforeFirstSetup() throws Exception {
        assertFalse(service.allowedAddr(ip("127.0.0.1")));
    }
}
