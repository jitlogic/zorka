/*
 * Copyright (c) 2012-2026 Rafał Lewczuk All Rights Reserved.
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

package com.jitlogic.zorka.core.test.integ;

import com.jitlogic.zorka.common.tracedata.PerfTextChunk;
import com.jitlogic.zorka.core.integ.TcpTextOutput;
import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** {@link TcpTextOutput} and a server that accepts a connection and never reads it. */
public class TcpTextOutputWriteTimeoutUnitTest {

    private ServerSocket server;
    private Socket deaf;
    private TcpTextOutput output;

    @After
    public void close() throws IOException {
        // The server's side first: it ends a write that is still blocked.
        if (server != null) server.close();
        if (deaf != null) deaf.close();
        if (output != null) output.stop();
    }

    @Test(timeout = 15000)
    public void givesUpAMessageTheServerDoesNotReadAndSendsTheNextOne() throws Exception {
        server = new ServerSocket();
        server.setReceiveBufferSize(64 * 1024);
        server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0));
        server.setSoTimeout(10000);
        Map<String, String> config = new HashMap<String, String>();
        config.put("addr", "127.0.0.1:" + server.getLocalPort());
        config.put("timeout", "500");
        output = new TcpTextOutput("write-timeout", config);
        output.start();
        byte[] next = "zorka.next 1 1\n".getBytes(StandardCharsets.UTF_8);

        // Far more than the socket buffers of both sides hold.
        output.submit(new PerfTextChunk("metrics", new byte[16 * 1024 * 1024]));
        output.submit(new PerfTextChunk("metrics", next));
        deaf = server.accept();

        assertArrayEquals(next, receive(server));
    }

    /** @return what the next connection to the server sends until it closes */
    private static byte[] receive(ServerSocket server) throws IOException {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(5000);
            InputStream is = socket.getInputStream();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buf = new byte[256];
            for (int n = is.read(buf); n >= 0; n = is.read(buf)) {
                bytes.write(buf, 0, n);
            }
            return bytes.toByteArray();
        }
    }
}
