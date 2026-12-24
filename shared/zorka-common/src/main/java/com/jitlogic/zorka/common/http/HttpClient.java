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

package com.jitlogic.zorka.common.http;

import com.jitlogic.zorka.common.stats.MethodCallStatistic;
import com.jitlogic.zorka.common.stats.MethodCallStatistics;
import com.jitlogic.zorka.common.util.TlsContextBuilder;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaRuntimeException;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.SocketFactory;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Map;
import java.util.regex.Matcher;

import static com.jitlogic.zorka.common.http.HttpProtocol.REG_URL_PROTO;
import static com.jitlogic.zorka.common.http.HttpProtocol.RE_URL;

/**
 * HTTP client using streams.
 */
public class HttpClient implements HttpHandler, Closeable {

    private static Logger log = LoggerFactory.getLogger(HttpClient.class);

    private int port;
    private boolean tls;
    private InetAddress addr;
    private String host;

    private Socket socket;
    private BufferedOutputStream output;

    private String baseUri;

    private HttpConfig config;

    private SocketFactory socketFactory;

    private MethodCallStatistic evtConnects, evtCalls;


    public HttpClient(HttpConfig config, String baseUrl, MethodCallStatistics stats) {
        this.config = config;

        Matcher m = RE_URL.matcher(baseUrl);
        if (!m.matches()) throw new HttpException("Invalid URL: " + baseUrl);

        this.evtCalls = stats.getMethodCallStatistic("HttpClientCalls");
        this.evtConnects = stats.getMethodCallStatistic("HttpClientConnects");

        this.tls = "https".equalsIgnoreCase(m.group(REG_URL_PROTO));
        String pstr = m.group(HttpProtocol.REG_URL_PORT);
        this.port = (pstr != null) ? Integer.parseInt(pstr.substring(1)) : tls ? 443 : 80;
        try {
            this.host = m.group(HttpProtocol.REG_URL_ADDR);
            this.addr = InetAddress.getByName(this.host);
            this.config.setHost(this.host);
        } catch (UnknownHostException e) {
            throw new HttpException("Error resolving host: " + m.group(2));
        }

        this.baseUri = m.group(4) != null ? m.group(4) : "/";

        if (!tls) {
            socketFactory = SocketFactory.getDefault();
        } else {
            socketFactory = config.getSslContext().getSocketFactory();
        }
    }


    /**
     * Sends a request and returns its response. A failed attempt is repeated, up to {@link HttpConfig#getMaxRetries()}
     * attempts in all, only if no byte of the response was read (the write failed, or the connection ended before the
     * answer, as a kept-alive one closed by the peer does). After the first byte the server has most likely handled the
     * request, so it is not sent again. Neither is it after a read timeout ({@link HttpConfig#getReadTimeout()}): a
     * request that was written may have been handled although nothing was answered. A failed connect ends the call at
     * once.
     * <p/>
     * {@link HttpMessage#getSends()} of the request tells how many attempts wrote it, or began to.
     *
     * @throws HttpException if the server cannot be connected to, or if the call ends without a complete response
     */
    @Override
    public HttpMessage handle(HttpMessage req) {

        Exception e = null;

        for (int i = 0; i < config.getMaxRetries(); i++) {
            // Outside of the try block: a failed connect ends the call.
            if (socket == null || !socket.isConnected()) {
                connect();
            }
            ResponseStream input = null;
            try {
                req.countSend();
                new HttpEncoder(config, baseUri, output).handle(req);
                output.flush();
                input = new ResponseStream(socket.getInputStream());
                HttpDecoder decoder = new HttpDecoder(input, config);
                HttpMessage msg = decoder.decodeResponse(req.getMethod());
                // An interim response (1xx, RFC 9110, 15.2) is not the answer: skip it and read the final
                // response that follows on the same connection. 101 Switching Protocols is returned as it is.
                while (msg.getStatus() >= 100 && msg.getStatus() < 200 && msg.getStatus() != 101) {
                    msg = decoder.decodeResponse(req.getMethod());
                }
                evtCalls.logCall();
                if (decoder.isStreamEnded() || !msg.keepsConnection()) close(); // the next call connects again
                return msg;
            } catch (Exception e1) {
                e = e1;
                close();
                // In both cases the server has, or may have, handled the request.
                if (input != null && input.started || isTimeout(e1)) break;
            }
        }

        throw new HttpException("Error executing HTTP call", e);
    }


    /** A wrapped one too: the encoder and the decoder wrap I/O errors, and so do some JDKs in the TLS handshake. */
    private static boolean isTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) return true;
        }
        return false;
    }


    @Override
    public void close() {
        if (socket != null) {
            ZorkaUtil.close(socket);
            socket = null;
            output = null;
        }
    }


    private void connect() {
        try {
            socket = socketFactory.createSocket(addr, port);
            // Before the first write: it also covers the TLS handshake.
            socket.setSoTimeout(config.getReadTimeout());
            output = new BufferedOutputStream(socket.getOutputStream());
            evtConnects.logCall();
        } catch (IOException e) {
            close(); // the socket may be open: setting it up failed
            evtConnects.logError(1);
            throw new HttpException("Cannot connect to " + addr + ":" + port, e);
        }
    }


    /** The input of one attempt: notes whether any byte of the response has been read. */
    private static final class ResponseStream extends FilterInputStream {

        private boolean started;

        private ResponseStream(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) started = true;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) started = true;
            return n;
        }
    }


    public static HttpClient fromMap(Map<String,String> conf, MethodCallStatistics stats) {
        String url = conf.get("http.url");

        Matcher m = RE_URL.matcher(url);

        if (!m.matches()) {
            throw new ZorkaRuntimeException("Invalid URL: " + url);
        }

        HttpConfig httpConfig = new HttpConfig();
        httpConfig.setReadTimeout(ZorkaConfig.parseInt(conf.get("http.timeout"), 60000, "http.timeout"));

        if ("https".equalsIgnoreCase(m.group(REG_URL_PROTO))) {
            log.info("Creating TLS context for: {}", url);
            httpConfig.setSslContext(TlsContextBuilder.fromMap("http.", conf));
        }

        return new HttpClient(httpConfig, url, stats);
    }

}
