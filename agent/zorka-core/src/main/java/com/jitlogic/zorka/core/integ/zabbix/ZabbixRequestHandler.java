/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 *
 * ZORKA is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * ZORKA is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 *
 * You should have received a copy of the GNU General Public License along with
 * ZORKA. If not, see <http://www.gnu.org/licenses/>.
 */

package com.jitlogic.zorka.core.integ.zabbix;


import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import com.jitlogic.zorka.common.stats.AgentDiagnostics;
import com.jitlogic.zorka.core.integ.ZorkaRequestHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Zabbix request handler is used by ZabbixAgent thread to parse queries from zabbix server and format responses.
 * It handles single request, new instance of ZabbixRequestHandler is created for each new request.
 */
public class ZabbixRequestHandler implements ZorkaRequestHandler {

    /**
     * Logger
     */
    private static final Logger log = LoggerFactory.getLogger(ZabbixRequestHandler.class);

    /**
     * Socket with established server connection.
     */
    private Socket socket;

    /**
     * Request string
     */
    private String req;

    /**
     * Timestamps of beginning and end of request handling.
     */
    private volatile long tStart, tStop;

    /**
     * Value returned if the key returns null or fails.
     */
    public static final String ZBX_NOTSUPPORTED = "ZBX_NOTSUPPORTED";


    /**
     * Standard constructor
     *
     * @param socket open socket (result from ServerSocket.accept())
     */
    public ZabbixRequestHandler(Socket socket) {
        this.socket = socket;
        this.tStart = System.nanoTime();

        AgentDiagnostics.inc(AgentDiagnostics.ZABBIX_REQUESTS);
    }


    /**
     * Zabbix protocol header magic number
     */
    private static final byte[] HEADER = {0x5a, 0x42, 0x58, 0x44, 0x01};


    /**
     * Maximum request length in bytes, framed or plain-text
     */
    private static final int MAX_REQUEST_LENGTH = 1024;


    /**
     * Receives and decodes zabbix request. null is returned for a framed request that is cut (in the length field or
     * the body) or whose declared length is negative or over the maximum request length. A plain-text request (without
     * the "ZBXD\x01" header) ends at the first newline or at the end of the stream. It may be up to 1024 bytes long, not
     * counting the newline, which is kept in the returned string; null is returned for a longer one.
     *
     * @param in input stream (from connection socket)
     * @return query string
     * @throws IOException if I/O error occurs
     */
    public static String decode(InputStream in) throws IOException {
        byte[] buf = new byte[MAX_REQUEST_LENGTH + 1]; // + 1: the newline of a plain-text request
        int pos = 0;

        long len = 0;

        boolean hasHdr = true;

        for (int b = in.read(); b != -1; b = in.read()) {
            if (b != 0x0a && pos == MAX_REQUEST_LENGTH) return null;
            buf[pos++] = (byte) b;
            if (b == 0x0a) {
                break;
            }
            if (pos == 5) {
                for (int i = 0; i < HEADER.length; i++) {
                    if (buf[i] != HEADER[i]) {
                        hasHdr = false;
                    }
                }

                if (hasHdr) {
                    pos = 0;
                    for (int i = 0; i < 8; i++) {
                        int c = in.read();
                        if (c == -1) {
                            return null;
                        }
                        len |= ((long) c) << (i * 8);
                    }
                    if (len < 0 || len > MAX_REQUEST_LENGTH) return null;
                    while (pos < len) {
                        int x = in.read(buf, pos, (int)(len-pos));
                        if (x > 0) {
                            pos += x;
                        } else {
                            return null;
                        }
                    }
                    break;
                } // hasHdr
            } // pos == 5
        } // for

        return new String(buf, 0, pos, StandardCharsets.UTF_8);
    }

    /**
     * Constructs and sends response
     *
     * @param resp response value
     * @throws IOException if I/O error occurs
     */
    private void send(String resp) throws IOException {
        OutputStream out = socket.getOutputStream();
        out.write(ZabbixUtils.zbx_format(resp));
        out.flush();
    } // send()


    @Override
    public String getReq() throws IOException {
        if (req == null) {
            String s = decode(socket.getInputStream());
            req = s != null ? s.trim() : null;
        }
        return req;
    } // getReq()


    @Override
    public void handleResult(Object rslt) {
        try {
            tStop = System.nanoTime();
            log.debug("OK [t={}ms] '{}' -> '{}'", (tStop - tStart) / 1000000L, req, rslt);
            AgentDiagnostics.inc(AgentDiagnostics.ZABBIX_TIME, tStop - tStart);
            send(serialize(rslt));
        } catch (IOException e) {
            log.error("I/O error returning result: {}", e.getMessage());
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                log.error("I/O error closing socket.", e);
            }
        }
    }


    /**
     * Serializes response. If it is JSON object, it will be serialized using toJSONString() method.
     * If it is null, ZBX_NOTSUPPORTED will be returned instead. In all other cases toString() method
     * will be used.
     *
     * @param obj arbitrary value
     * @return serialized (string) value
     */
    private String serialize(Object obj) {
        return obj != null ? obj.toString() : ZBX_NOTSUPPORTED;
    }


    @Override
    public void handleError(Throwable e) {
        AgentDiagnostics.inc(AgentDiagnostics.ZABBIX_ERRORS);
        try {
            this.tStop = System.nanoTime();
            String reply = ZBX_NOTSUPPORTED;
            if (e instanceof ZabbixKeyException) {
                log.debug("ERROR [t={}ms] '{}': {}", (tStop - tStart) / 1000000L, req, e.getMessage());
                reply += "\0" + e.getMessage();
            } else {
                log.error("ERROR [t={}ms] + '{}'", (tStop - tStart) / 1000000L, req, e);
            }
            AgentDiagnostics.inc(AgentDiagnostics.ZABBIX_TIME, tStop - tStart);
            send(reply);
        } catch (IOException e1) {
            log.error("I/O Error returning (error) result: {}", e.getMessage());
        } finally {
            try {
                socket.close();
            } catch (IOException e2) {
                log.error("I/O error closing socket.", e2);
            }
        }
    }
}
