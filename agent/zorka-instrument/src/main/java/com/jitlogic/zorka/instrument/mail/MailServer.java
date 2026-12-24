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

import java.util.Properties;

/**
 * The server a mail send goes to, chosen as {@code Service.connect} and the SMTP provider's
 * {@code protocolConnect} choose it. Values are taken as configured: no DNS lookup.
 */
final class MailServer {

    private final String address;
    private final Integer port;

    private MailServer(String address, Integer port) {
        this.address = address;
        this.port = port;
    }

    /**
     * @param host     host given to the sender or transport, or null
     * @param port     port given to it; not positive when none is given
     * @param protocol mail protocol; null is {@code smtp}
     * @param props    mail properties, or null
     * @return the address ({@code host}, else {@code mail.<protocol>.host}, else {@code mail.host}, else
     *         {@code localhost}) and the port ({@code port}, else {@code mail.<protocol>.port}, else the default of
     *         {@code smtp} and {@code smtps}; none for other protocols)
     */
    static MailServer resolve(String host, int port, String protocol, Properties props) {
        String proto = protocol != null ? protocol : "smtp";
        String prefix = "mail." + proto + ".";
        String address = host;
        if (address == null) {
            address = property(props, prefix + "host");
        }
        if (address == null) {
            address = property(props, "mail.host");
        }
        if (address == null || address.isEmpty()) {
            address = "localhost";
        }
        int p = port > 0 ? port : number(property(props, prefix + "port"));
        if (p <= 0) {
            if ("smtps".equals(proto)) {
                p = 465;
            } else if ("smtp".equals(proto)) {
                p = "true".equalsIgnoreCase(property(props, prefix + "ssl.enable")) ? 465 : 25;
            }
        }
        return new MailServer(address, p > 0 ? p : null);
    }

    /** @return the server address */
    String address() {
        return address;
    }

    /** @return the server port; null when the protocol has no default and none is configured */
    Integer port() {
        return port;
    }

    /** A string property, or a number or boolean put into the map (the providers accept both). */
    private static String property(Properties props, String key) {
        if (props == null) {
            return null;
        }
        String value = props.getProperty(key);
        if (value != null) {
            return value;
        }
        Object o = props.get(key);
        return o instanceof Number || o instanceof Boolean ? o.toString() : null;
    }

    private static int number(String s) {
        if (s == null) {
            return -1;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
