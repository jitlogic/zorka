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

package com.jitlogic.zorka.core.spy.output;

import com.jitlogic.zorka.common.cbor.CborResendException;
import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.util.*;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.Random;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.jitlogic.zorka.common.tracedata.HttpConstants.*;
import static com.jitlogic.zorka.common.util.ZorkaConfig.parseInt;

public abstract class ZicoHttpOutput extends ZorkaAsyncThread<SymbolicRecord> {

    /** Default length of the output queue (records waiting for the sender thread), {@code tracer.net.http.qlen}. */
    public static final int DEFAULT_QLEN = 4096;

    private static final Logger LOG = LoggerFactory.getLogger(ZicoHttpOutput.class);

    protected String sessionID;

    protected boolean isClean = true;

    /** The record being sent has already had a 401. Cleared by the subclass before the first try of each record. */
    protected boolean sessionExpired;

    protected String submitTraceUrl, submitAgentUrl;

    protected int retries;
    protected long retryTime, retryTimeExp;

    protected SymbolRegistry registry;

    protected ZorkaConfig config;

    protected HttpHandler httpClient;

    protected Random rand = new Random();

    public ZicoHttpOutput(ZorkaConfig config, Map<String,String> conf, SymbolRegistry registry, HttpHandler httpClient) {
        super("ZORKA-CBOR-OUTPUT", queueLength(conf), 1);

        this.config = config;

        String url = "/agent/";

        this.submitAgentUrl = url + "submit/agd";
        this.submitTraceUrl = url + "submit/trc";

        this.retries = parseInt(conf.get("http.retries"), 10, "tracer.net.http.retries");
        this.retryTime = parseInt(conf.get("http.retry.time"), 125, "tracer.net.http.retry.time");
        this.retryTimeExp = parseInt(conf.get("http.retry.exp"), 2, "tracer.net.http.retry.exp");
        this.registry = registry;

        this.httpClient = httpClient;

        this.sessionID = String.format("%016x", rand.nextLong());
    }

    /**
     * Reads the queue length from {@code http.qlen} of the output configuration ({@code tracer.net.http.qlen} in the agent
     * configuration) and logs the effective value. An invalid value falls back to the default, with a warning.
     */
    static int queueLength(Map<String,String> conf) {
        String val = conf.get("http.qlen");
        int qlen = DEFAULT_QLEN;
        if (val != null) {
            String v = val.trim();
            try {
                if (v.matches("\\d+")) {
                    qlen = Integer.parseInt(v);
                } else {
                    LOG.warn("Invalid tracer.net.http.qlen = '{}': using the default {}", val, DEFAULT_QLEN);
                }
            } catch (NumberFormatException e) {
                LOG.warn("Invalid tracer.net.http.qlen = '{}': using the default {}", val, DEFAULT_QLEN);
            }
        }
        LOG.info("Trace output queue length (tracer.net.http.qlen): {}", qlen);
        return qlen;
    }

    /** zico has surely not stored what the request held. */
    protected static class RefusedException extends ZorkaRuntimeException {
        RefusedException(String msg, Throwable cause) {
            super(msg, cause);
        }
    }

    /**
     * Sends one request.
     * <p/>
     * zico answers 401 when it does not know the session (it was restarted, or the session expired). It never sends 412,
     * which is handled alike.
     *
     * @throws CborResendException for the first 401 of a record ({@link #sessionExpired}), when retries are configured
     * ({@code retries > 0}; with none, the record is not sent again, so the 401 is an error), and for every 412: a new
     * session has to be started and the record sent again; {@code isRefused()} tells whether zico surely stored nothing
     * of the request, by the same rule as {@link RefusedException}. A second 401 of the same record is no expired session
     * (e.g. a proxy in front of zico that wants credentials) and throws as any other 4xx does: RefusedException, or
     * ZorkaRuntimeException when the HTTP client sent the request again by itself, with {@code Server error: 401 <uri>}
     * @throws RefusedException when nothing was sent (no connection), or when the request was sent once and the reply is
     * one that zico gives only when it stored nothing: 4xx, and 500 (the store failed, and it stores all Spans of a
     * chunk or none). Any other 5xx is that of a proxy, which may have lost zico's own reply. After a request that the
     * HTTP client sent again by itself, the reply says nothing about the first one.
     */
    protected void send(byte[] body, int bodyLength, String uri, long traceId1, long traceId2, boolean reset) {
        HttpMessage req = HttpMessage.POST(uri, ZorkaUtil.clipArray(body, 0, bodyLength),  // TODO this is inefficient
                HDR_ZORKA_SESSION_ID, sessionID,
                HDR_ZORKA_SESSION_RESET, ""+reset,
                "Content-Type", ZORKA_CBOR_CONTENT_TYPE);
        if ((traceId1 | traceId2) != 0) {
            // 16 or 32 digits, as DTraceContext.getTraceIdHex() writes the id
            req.header(HDR_ZORKA_TRACE_ID,
                    traceId2 != 0 ? ZorkaUtil.hex(traceId1, traceId2) : ZorkaUtil.hex(traceId1));
        }
        HttpMessage res;
        try {
            res = httpClient.handle(req);
        } catch (HttpException e) {
            throw req.getSends() == 0 ? new RefusedException(e.getMessage(), e) : e;
        }
        if (res.getStatus() < 300) {
            if (log.isTraceEnabled()) log.trace("Submitted: " + uri + " : " + ZorkaUtil.hex(traceId1, traceId2));
        } else {
            if (log.isTraceEnabled()) {
                log.trace("ERROR at send(): uri=" + uri + ", status=" + res.getStatus() + ", data=" + ZorkaUtil.hex(body, bodyLength)
                    + ": " + new String(body, 0, bodyLength, Charset.defaultCharset()));
            }
            boolean refused = res.getStatus() >= 400 && res.getStatus() <= 500 && req.getSends() <= 1;
            boolean firstUnauthorized = res.getStatus() == 401 && !sessionExpired && retries > 0;
            if (firstUnauthorized) {
                sessionExpired = true;
            }
            if (firstUnauthorized || res.getStatus() == 412) {
                throw new CborResendException("Resend.", refused);
            }
            String msg = "Server error: " + res.getStatus() + " " + uri;
            throw refused ? new RefusedException(msg, null) : new ZorkaRuntimeException(msg);
        }
    }

}
