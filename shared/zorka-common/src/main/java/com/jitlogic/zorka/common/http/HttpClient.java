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
import com.jitlogic.zorka.common.util.WriteTimeout;
import com.jitlogic.zorka.common.util.ZorkaConfig;
import com.jitlogic.zorka.common.util.ZorkaRuntimeException;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.SocketFactory;
import javax.net.ssl.SSLSocketFactory;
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

    /** The TCP connection. */
    private Socket tcp;
    /** What is read and written: {@link #tcp}, or TLS over it. */
    private Socket socket;
    private BufferedOutputStream output;

    private String baseUri;

    private HttpConfig config;

    /** Null without TLS. */
    private SSLSocketFactory sslFactory;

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

        if (tls) {
            sslFactory = config.getSslContext().getSocketFactory();
        }
    }


    /**
     * Sends a request and returns its response. A failed attempt is repeated, up to {@link HttpConfig#getMaxRetries()}
     * attempts in all, only if no byte of the response was read (the write failed, or the connection ended before the
     * answer, as a kept-alive one closed by the peer does). After the first byte the server has most likely handled the
     * request, so it is not sent again. Neither is it after a read timeout ({@link HttpConfig#getReadTimeout()}): a
     * request that was written may have been handled although nothing was answered. The same limit applies to writing
     * the request, as a server that stops reading blocks the write: the connection is closed then, and the request is
     * not sent again either. A failed connect ends the call at once.
     * <p/>
     * An {@code Error} is passed on as it is, without another attempt. The connection is closed then too: it may hold
     * half a request, or a response that the next call would take for its own.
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
                write(req);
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
                abort();
                // In both cases the server has, or may have, handled the request.
                if (input != null && input.started || isTimeout(e1)) break;
            } catch (Error error) {
                abort();
                throw error;
            }
        }

        throw new HttpException("Error executing HTTP call", e);
    }


    /** Closes the connection of a failed call. */
    private void abort() {
        // TCP first: closing a TLS socket writes to it, which blocks while the server does not read.
        ZorkaUtil.close(tcp);
        close();
    }


    /** Writes one request within the time limit; over TLS the handshake, on the first write, included. */
    private void write(HttpMessage req) throws IOException {
        WriteTimeout.limit(tcp, config.getReadTimeout(), () -> {
            new HttpEncoder(config, baseUri, output).handle(req);
            output.flush();
        });
    }


    /** A wrapped one too: the encoder and the decoder wrap I/O errors, and so do some JDKs in the TLS handshake. */
    private static boolean isTimeout(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) return true;
        }
        return false;
    }


    /** Closes the connection; over TLS with {@code close_notify}, unless writing that takes longer than the read timeout. */
    @Override
    public void close() {
        if (socket != tcp) {
            // TLS: closing it writes close_notify, which blocks while the server does not read.
            try {
                WriteTimeout.limit(tcp, config.getReadTimeout(), () -> ZorkaUtil.close(socket));
            } catch (IOException e) {
                // Not passed on: handle() closes after a complete answer, which is to be returned.
                log.debug("Closed the connection to {}:{} without close_notify", addr, port, e);
            }
        }
        ZorkaUtil.close(tcp); // all there is without TLS, or if TLS could not be put on it
        socket = null;
        tcp = null;
        output = null;
    }


    private void connect() {
        try {
            tcp = SocketFactory.getDefault().createSocket(addr, port);
            // Before the first write: it also covers the TLS handshake.
            tcp.setSoTimeout(config.getReadTimeout());
            // TLS over a socket kept here: only closing that one ends a blocked write.
            socket = sslFactory != null ? sslFactory.createSocket(tcp, host, port, true) : tcp;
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
