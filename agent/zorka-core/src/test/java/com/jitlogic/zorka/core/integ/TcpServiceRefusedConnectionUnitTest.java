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
import org.junit.Assume;
import org.junit.Test;
import org.slf4j.impl.MemoryTrapper;
import org.slf4j.impl.ZorkaLogLevel;
import org.slf4j.impl.ZorkaLoggerFactory;
import org.slf4j.impl.ZorkaTrapper;

import java.net.BindException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.Properties;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * A connection refused by TcpService must be logged with the address of the peer that was refused,
 * not with the address the service listens on. Real loopback sockets; the client binds to 127.0.0.2
 * so that peer and listen addresses differ.
 */
public class TcpServiceRefusedConnectionUnitTest {

    @Test
    public void refusedConnectionLogsPeerAddress() throws Exception {
        Properties props = new Properties();
        props.setProperty("zabbix.listen.addr", "127.0.0.1");
        props.setProperty("zabbix.listen.port", "0");
        props.setProperty("zabbix.server.addr", "127.0.0.3");
        TcpService service = new TcpService(new ZorkaConfig(props), null, null, "zabbix", "127.0.0.1", 10055, 10000);

        MemoryTrapper trapper = new MemoryTrapper();
        ZorkaTrapper oldTrapper = ZorkaLoggerFactory.getInstance().swapTrapper(trapper);
        trapper.drain();
        try {
            service.restart();

            Socket client = null;
            try {
                client = new Socket(InetAddress.getByName("127.0.0.1"), service.localPort(),
                        InetAddress.getByName("127.0.0.2"), 0);
            } catch (BindException e) {
                Assume.assumeTrue("127.0.0.2 is not bindable on this host: " + e, false);
            }
            try {
                client.setSoTimeout(2000);
                // the service refuses the connection by closing it
                assertTrue("refused connection was not closed", client.getInputStream().read() == -1);
            } finally {
                client.close();
            }

            String warning = refusedWarning(trapper);
            assertNotNull("no 'connection attempt' warning logged", warning);
            assertTrue("warning must name the refused peer 127.0.0.2: " + warning, warning.contains("/127.0.0.2"));
            assertTrue("warning must name the prefix: " + warning, warning.contains("'zabbix'"));
            assertFalse("warning must not name the listen address: " + warning, warning.contains("/127.0.0.1"));
        } finally {
            service.stop();
            ZorkaLoggerFactory.getInstance().swapTrapper(oldTrapper);
        }
    }

    private static String refusedWarning(MemoryTrapper trapper) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        while (true) {
            for (MemoryTrapper.TrapperMessage m : trapper.getAll()) {
                if (m.getLogLevel() == ZorkaLogLevel.WARN && "TcpService".equals(m.getTag())
                        && m.getMsg().contains("connection attempt")) {
                    return m.getMsg();
                }
            }
            if (System.currentTimeMillis() > deadline) {
                return null;
            }
            Thread.sleep(10);
        }
    }
}
