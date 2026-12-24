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
package com.jitlogic.zorka.instrument.mail.fake;

import java.util.Properties;

/** The getters and the {@code session} field of Spring's {@code JavaMailSenderImpl}. */
public class FakeSender {

    private final String host;
    private final int port;
    private final String protocol;
    private final Properties javaMailProperties;
    private final FakeSession session;
    private int sessionCalls;

    /** @param protocol null when {@code setProtocol} was not called, as by default on the real one */
    public FakeSender(String host, int port, String protocol, Properties javaMailProperties, FakeSession session) {
        this.host = host;
        this.port = port;
        this.protocol = protocol;
        this.javaMailProperties = javaMailProperties;
        this.session = session;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getProtocol() {
        return protocol;
    }

    public Properties getJavaMailProperties() {
        return javaMailProperties;
    }

    /** The real one is synchronized and creates the Session: a Probe must not call it. */
    public synchronized FakeSession getSession() {
        sessionCalls++;
        return session;
    }

    public int sessionCalls() {
        return sessionCalls;
    }
}
