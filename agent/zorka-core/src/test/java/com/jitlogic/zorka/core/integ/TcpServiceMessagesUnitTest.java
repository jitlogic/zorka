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

import com.jitlogic.zorka.common.util.ConfigLayer;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.core.AgentConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.assertEquals;

/** Which names {@code TcpService} shows for its address settings, and when it points to {@code zorka.properties}. */
public class TcpServiceMessagesUnitTest {

    /** No DNS is asked: an IPv6 literal that is not closed is refused at once. */
    private static final String BAD_ADDR = "[bad";

    private MemoryTrapper trapper;
    private ZorkaTrapper oldTrapper;
    private boolean unresolvable = true;

    @Before
    public void setUp() {
        trapper = new MemoryTrapper();
        oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
    }

    @After
    public void tearDown() {
        trapper.drain();
        ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
    }

    private TcpService service(ZorkaConfig config) {
        return new TcpService(config, null, null, "zabbix", "127.0.0.1", 10055, 10000) {
            @Override
            InetAddress resolve(String host) throws UnknownHostException {
                if (unresolvable) {
                    throw new UnknownHostException(host);
                }
                return InetAddress.getByName("127.0.0.1");
            }
        };
    }

    private List<String> errors() {
        List<String> rslt = new ArrayList<String>();
        for (MemoryTrapper.TrapperMessage m : trapper.drain()) {
            if (m.getLogLevel() == ZorkaLogLevel.ERROR) {
                rslt.add(m.getMsg());
            }
        }
        return rslt;
    }

    /** Runs setup() in each situation that gives a message, and returns the messages. */
    private List<String> messagesOf(ZorkaConfig config) {
        TcpService service = service(config);

        // Nothing is known from before.
        config.setCfg("zabbix.listen.addr", BAD_ADDR);
        config.setCfg("zabbix.server.addr", "zbx");
        service.setup();
        List<String> rslt = errors();

        // Both addresses are known now.
        config.setCfg("zabbix.listen.addr", "127.0.0.1");
        unresolvable = false;
        service.setup();
        config.setCfg("zabbix.listen.addr", BAD_ADDR);
        unresolvable = true;
        service.setup();
        rslt.addAll(errors());
        return rslt;
    }

    @Test
    public void textsWithoutNames() {
        Properties props = new Properties();
        props.setProperty("zorka.home.dir", "/nonexistent");

        assertEquals(Arrays.asList(
                "Cannot parse zabbix.listen.addr in zorka.properties",
                "Cannot parse zabbix.server.addr in zorka.properties",
                "Cannot resolve zabbix.listen.addr = '[bad', keeping the previous listen address /127.0.0.1",
                "Cannot resolve 'zbx' in zabbix.server.addr, keeping its previous address /127.0.0.1"),
                messagesOf(new AgentConfig(props)));
    }

    /** With names and without a home directory there is no {@code zorka.properties} to point at. */
    @Test
    public void textsWithNamesAndWithoutHomeDirectory() {
        ZorkaConfig config = new AgentConfig(Collections.<ConfigLayer>emptyList(),
                key -> "<" + key.replace('.', '_') + ">");

        assertEquals(Arrays.asList(
                "Cannot parse <zabbix_listen_addr>",
                "Cannot parse <zabbix_server_addr>",
                "Cannot resolve <zabbix_listen_addr> = '[bad', keeping the previous listen address /127.0.0.1",
                "Cannot resolve 'zbx' in <zabbix_server_addr>, keeping its previous address /127.0.0.1"),
                messagesOf(config));
    }
}
