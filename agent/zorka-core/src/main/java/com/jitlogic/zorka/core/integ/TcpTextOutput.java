/*
 * Copyright (c) 2012-2020 Rafał Lewczuk All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jitlogic.zorka.core.integ;

import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.common.util.ZorkaAsyncThread;
import com.jitlogic.zorka.common.util.WriteTimeout;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public class TcpTextOutput extends ZorkaAsyncThread<PerfTextChunk> {

    private static Logger log = LoggerFactory.getLogger(TcpTextOutput.class);

    private String host = "127.0.0.1";
    private int port = 9999;
    private int timeout;

    public TcpTextOutput(String name, Map<String,String> config) {
        super(name);

        // TODO parse addr = host:port if present
        if (config.get("addr") != null) {
            String addr = config.get("addr").trim();
            if (addr.contains(":")) {
                String[] s = addr.split(":");  // TODO use regex
                this.host = s[0];
                this.port = Integer.parseInt(s[1]);  // TODO proper host:port parsing function, common for all
            } else {
                this.host = addr;
            }
        } else {
            if (config.get("host") != null) {
                this.host = config.get("host");
            }

            String pstr = config.get("port");
            if (pstr != null) {
                pstr = pstr.trim();
                if (pstr.matches("\\d+")) {
                    this.port = Integer.parseInt(pstr);
                } else {
                    log.error("Cannot parse TCP port number: '{}'", pstr);
                }
            }

        }

        this.timeout = ZorkaConfig.parseInt(config.get("timeout"), 30000, "TCP timeout");
    }

    @Override
    protected void process(List<PerfTextChunk> msgs) {
        log.debug("Received {} messages to send.", msgs.size());
        for (PerfTextChunk msg : msgs) {
            if (log.isTraceEnabled()) {
                log.trace("Sending data to {}:{}: {}", host, port,
                        new String(msg.getData(), StandardCharsets.UTF_8));
            }
            Socket socket = null;
            try {
                socket = new Socket(host, port);
                OutputStream os = socket.getOutputStream();
                // Nothing is read: the limit is for a server that stops reading, which would block the write.
                WriteTimeout.limit(socket, timeout, () -> {
                    os.write(msg.getData());
                    os.flush();
                });
                // TODO AgentDiagnostics.inc(true, AgentDiagnostics.COUNTER_ID);
            } catch (IOException e) {
                log.error("Error sending data to {}:{}", host, port, e);
            } finally {
                try {
                    if (socket != null) {
                        socket.close();
                    }
                } catch (Exception e) {
                    log.error("Error closing socket to {}:{}", host, port, e);
                }
            }
        }
    }
}
