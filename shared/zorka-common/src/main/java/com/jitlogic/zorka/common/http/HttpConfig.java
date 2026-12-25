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

import javax.net.ssl.SSLContext;
import java.security.NoSuchAlgorithmException;

public class HttpConfig {

    private static final int MAX_RETRIES = 3;
    public static final int KEEP_ALIVE = 30;
    /** Default of {@link #getReadTimeout()}, in milliseconds. */
    public static final int READ_TIMEOUT = 30000;
    public static final int MAX_LINE_SIZE = 32 * 1024;
    public static final int MAX_BODY_SIZE = 8 * 1024 * 1024;
    /** All header lines of one message together, their CR LF included. */
    public static final int MAX_HEADERS_SIZE = 64 * 1024;

    private int keepAliveTimeout = KEEP_ALIVE;
    private int maxLineSize = MAX_LINE_SIZE;
    private int maxBodySize = MAX_BODY_SIZE;
    private int maxHeadersSize = MAX_HEADERS_SIZE;
    /** Number of attempts to send a request, the first one included (not the number of retries). */
    private int maxRetries = MAX_RETRIES;
    private int readTimeout = READ_TIMEOUT;

    private String host;

    private SSLContext sslContext;

    public SSLContext getSslContext() {
        try {
            return sslContext != null ? sslContext : SSLContext.getDefault();
        } catch (NoSuchAlgorithmException e) {
            throw new HttpException("Error initializing SSL context", e);
        }
    }

    public void setSslContext(SSLContext context) {
        this.sslContext = context;
    }

    /**
     * For a server: the seconds it advertises in {@code Keep-Alive}; 2 seconds past them it closes a connection whose
     * client keeps it waiting.
     */
    public int getKeepAliveTimeout() {
        return keepAliveTimeout;
    }

    public void setKeepAliveTimeout(int keepAliveTimeout) {
        this.keepAliveTimeout = keepAliveTimeout;
    }

    public int getMaxLineSize() {
        return maxLineSize;
    }

    public void setMaxLineSize(int maxLineSize) {
        this.maxLineSize = maxLineSize;
    }

    public int getMaxBodySize() {
        return maxBodySize;
    }

    public void setMaxBodySize(int maxBodySize) {
        this.maxBodySize = maxBodySize;
    }

    public int getMaxHeadersSize() {
        return maxHeadersSize;
    }

    public void setMaxHeadersSize(int maxHeadersSize) {
        this.maxHeadersSize = maxHeadersSize;
    }

    public String getKeepAliveString() {
        return "timeout=" + keepAliveTimeout;
    }

    /** @return number of attempts to send a request, the first one included (not the number of retries) */
    public int getMaxRetries() {
        return maxRetries;
    }

    /** @param maxRetries number of attempts to send a request, the first one included (not the number of retries) */
    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    /**
     * @return milliseconds one read from the server may block, and writing one request, or closing a TLS connection,
     * may take, 0 = no limit; used by {@link HttpClient} only
     */
    public int getReadTimeout() {
        return readTimeout;
    }

    /**
     * @param readTimeout milliseconds one read from the server may block, and writing one request, or closing a TLS
     * connection, may take, 0 = no limit; used by {@link HttpClient} only
     */
    public void setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }
}
