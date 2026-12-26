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

import com.jitlogic.zorka.common.tracedata.SymbolRegistry;
import com.jitlogic.zorka.common.tracedata.SymbolicRecord;
import com.jitlogic.zorka.common.util.*;
import java.util.Map;
import java.util.Random;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.jitlogic.zorka.common.util.ZorkaConfig.parseInt;

public abstract class ZicoOutput extends ZorkaAsyncThread<SymbolicRecord> {

    /** Default length of the output queue (records waiting for the sender thread), {@code tracer.net.http.qlen}. */
    public static final int DEFAULT_QLEN = 4096;

    private static final Logger LOG = LoggerFactory.getLogger(ZicoOutput.class);

    protected String sessionID;

    protected boolean isClean = true;

    /** The record being sent has had its one expired session. Cleared by the subclass before its first try. */
    protected boolean sessionExpired;

    protected int retries;
    protected long retryTime, retryTimeExp;

    protected SymbolRegistry registry;

    protected ZorkaConfig config;

    protected TraceTransport transport;

    protected Random rand = new Random();

    public ZicoOutput(ZorkaConfig config, Map<String,String> conf, SymbolRegistry registry, TraceTransport transport) {
        super("ZORKA-CBOR-OUTPUT", queueLength(config, conf), 1, transport.mayWait());

        this.config = config;

        this.retries = parseInt(conf.get("http.retries"), 10, "tracer.net.http.retries");
        this.retryTime = parseInt(conf.get("http.retry.time"), 125, "tracer.net.http.retry.time");
        this.retryTimeExp = parseInt(conf.get("http.retry.exp"), 2, "tracer.net.http.retry.exp");
        this.registry = registry;

        this.transport = transport;

        this.sessionID = String.format("%016x", rand.nextLong());

        // last: from now on any thread may call it
        transport.onChange(this::wakeUp);
    }

    /** The records wait in the queue while the transport takes no data. */
    @Override
    protected boolean canTake() {
        return transport.canTake();
    }

    /**
     * Reads the queue length from {@code http.qlen} of the output configuration ({@code tracer.net.http.qlen} in the agent
     * configuration) and logs the effective value. An invalid value falls back to the default, with a warning.
     */
    static int queueLength(ZorkaConfig config, Map<String,String> conf) {
        String key = config.nameOf("tracer.net.http.qlen");
        String val = conf.get("http.qlen");
        int qlen = DEFAULT_QLEN;
        if (val != null) {
            String v = val.trim();
            try {
                if (v.matches("\\d+")) {
                    qlen = Integer.parseInt(v);
                } else {
                    LOG.warn("Invalid {} = '{}': using the default {}", key, val, DEFAULT_QLEN);
                }
            } catch (NumberFormatException e) {
                LOG.warn("Invalid {} = '{}': using the default {}", key, val, DEFAULT_QLEN);
            }
        }
        LOG.info("Trace output queue length ({}): {}", key, qlen);
        return qlen;
    }

    /**
     * Sends one block of the record being sent.
     * <p/>
     * The transport may take an answer for an expired session only once in a record ({@link #sessionExpired}), and only
     * when retries are configured ({@code retries > 0}; with none, the record is not sent again, so the answer is an
     * error). A second such answer for the same record is no expired session (e.g. a proxy in front of zico that wants
     * credentials).
     *
     * @return what became of the block; anything but STORED: the record is to be sent again, in a new session
     */
    protected TraceTransport.Answer send(int kind, byte[] body, int length, long traceId1, long traceId2,
                                         boolean reset) {
        TraceTransport.Answer answer = transport.send(kind, sessionID, traceId1, traceId2, reset, body, length,
                retries > 0 && !sessionExpired);
        if (answer.sessionExpired()) {
            sessionExpired = true;
        }
        return answer;
    }

}
