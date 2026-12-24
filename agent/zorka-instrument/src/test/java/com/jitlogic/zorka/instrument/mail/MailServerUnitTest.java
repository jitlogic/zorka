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
package com.jitlogic.zorka.instrument.mail;

import org.junit.Test;

import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Server address and port of a send, as {@code Service.connect} and Angus {@code protocolConnect} choose them. */
public class MailServerUnitTest {

    private static Properties props(String... pairs) {
        Properties p = new Properties();
        for (int i = 0; i < pairs.length; i += 2) {
            p.setProperty(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private static void assertServer(String address, Integer port, String host, int explicitPort, String protocol,
                                     Properties props) {
        MailServer server = MailServer.resolve(host, explicitPort, protocol, props);
        assertEquals("address", address, server.address());
        assertEquals("port", port, server.port());
    }

    @Test
    public void explicitHostAndPortWin() {
        assertServer("smtp.x", 587, "smtp.x", 587, "smtp", props("mail.smtp.host", "other", "mail.smtp.port", "1"));
    }

    @Test
    public void protocolPropertiesComeNext() {
        assertServer("a", 2525, null, -1, "smtp", props("mail.smtp.host", "a", "mail.smtp.port", "2525",
            "mail.host", "other"));
    }

    @Test
    public void mailHostIsTheFallbackOfTheProtocolHost() {
        assertServer("b", 25, null, -1, "smtp", props("mail.host", "b"));
    }

    @Test
    public void defaultsAreLocalhostAndTheProtocolPort() {
        assertServer("localhost", 25, null, -1, "smtp", props());
        assertServer("localhost", 465, null, -1, "smtps", props());
        assertServer("h", 465, "h", -1, "smtp", props("mail.smtp.ssl.enable", "true"));
    }

    @Test
    public void anEmptyHostIsLocalhost() {
        assertServer("localhost", 25, "", -1, "smtp", props("mail.smtp.host", "a"));
    }

    @Test
    public void aPortThatIsNoPositiveIntegerIsIgnored() {
        assertServer("h", 25, "h", -1, "smtp", props("mail.smtp.port", "abc"));
        assertServer("h", 25, "h", -1, "smtp", props("mail.smtp.port", "-1"));
        assertServer("h", 25, "h", 0, "smtp", props());
    }

    @Test
    public void otherProtocolsHaveNoDefaultPort() {
        assertServer("h", null, "h", -1, "imap", props());
        assertServer("h", null, "h", -1, "imap", props("mail.imap.ssl.enable", "true"));
    }

    @Test
    public void aNullProtocolIsSmtp() {
        assertServer("a", 2525, null, -1, null, props("mail.smtp.host", "a", "mail.smtp.port", "2525"));
    }

    @Test
    public void nullPropertiesAreNoProperties() {
        assertServer("localhost", 25, null, -1, "smtp", null);
    }

    @Test
    public void theDefaultsChainIsRead() {
        Properties p = new Properties(props("mail.smtp.host", "d", "mail.smtp.port", "26"));
        assertServer("d", 26, null, -1, "smtp", p);
    }

    /** Angus takes numbers and booleans put into the properties, which {@code getProperty} does not see. */
    @Test
    public void numbersAndBooleansPutIntoThePropertiesCount() {
        Properties p = props();
        p.put("mail.smtp.port", 3025);
        assertServer("h", 3025, "h", -1, "smtp", p);
        Properties ssl = props();
        ssl.put("mail.smtp.ssl.enable", Boolean.TRUE);
        assertServer("h", 465, "h", -1, "smtp", ssl);
        Properties other = props();
        other.put("mail.smtp.host", new Object());
        assertServer("localhost", 25, null, -1, "smtp", other);
    }

    @Test
    public void noValueNoPort() {
        assertNull(MailServer.resolve("h", -1, "pop3", null).port());
    }
}
