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

package com.jitlogic.zorka.core.test.integ.support;

import com.jitlogic.zorka.core.integ.zabbix.ZabbixConnectionHandler;
import com.jitlogic.zorka.core.integ.zabbix.ZabbixKeyDispatcher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/** Zabbix passive protocol for tests: framed requests and replies over a fake socket. */
public final class ZabbixWire {

    private ZabbixWire() {
    }

    /** A socket reading a prepared request and collecting the reply. */
    public static class FakeSocket extends Socket {
        private final InputStream in;
        public final ByteArrayOutputStream out = new ByteArrayOutputStream();

        public FakeSocket(InputStream in) {
            this.in = in;
        }

        @Override
        public InputStream getInputStream() {
            return in;
        }

        @Override
        public OutputStream getOutputStream() {
            return out;
        }
    }

    /** @return {@code body} as UTF-8 in a {@code ZBXD} frame (bodies up to 255 bytes) */
    public static byte[] frame(String body) throws Exception {
        byte[] b = body.getBytes("UTF-8");
        byte[] rslt = new byte[13 + b.length];
        byte[] hdr = {'Z', 'B', 'X', 'D', 1, (byte) b.length, 0, 0, 0, 0, 0, 0, 0};
        System.arraycopy(hdr, 0, rslt, 0, hdr.length);
        System.arraycopy(b, 0, rslt, 13, b.length);
        return rslt;
    }

    /**
     * Sends one framed request through a passive agent session over the dispatcher. The reply is complete when this
     * returns only if the dispatcher answers synchronously (an error, or a connection executor running in place).
     *
     * @return the bytes the session wrote
     */
    public static byte[] reply(ZabbixKeyDispatcher dispatcher, String request) throws Exception {
        FakeSocket socket = new FakeSocket(new ByteArrayInputStream(frame(request)));
        new ZabbixConnectionHandler(dispatcher).getSession(socket, () -> { }).run();
        return socket.out.toByteArray();
    }
}
