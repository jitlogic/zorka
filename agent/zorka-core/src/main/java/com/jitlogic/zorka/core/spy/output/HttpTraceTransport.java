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

import com.jitlogic.zorka.common.http.HttpException;
import com.jitlogic.zorka.common.http.HttpHandler;
import com.jitlogic.zorka.common.http.HttpMessage;
import com.jitlogic.zorka.common.util.ZorkaRuntimeException;
import com.jitlogic.zorka.common.util.ZorkaUtil;
import java.nio.charset.Charset;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static com.jitlogic.zorka.common.tracedata.HttpConstants.*;

/**
 * Sends each block to zico as one HTTP request.
 * <p/>
 * zico answers 401 when it does not know the session (it was restarted, or the session expired). It never sends 412,
 * which is handled alike. The answer is, by the reply:
 * <ul>
 * <li>a status below 300: stored;</li>
 * <li>401 when the session may expire, and every 412: the session is unknown;</li>
 * <li>anything else (a 401 when the session may not expire, any other status, no connection, no reply): failed.</li>
 * </ul>
 * zico has surely stored nothing of the block when nothing was sent (no connection), or when the request was sent once
 * and the reply is one that zico gives only when it stored nothing: 4xx, and 500 (the store failed, and it stores all
 * Spans of a chunk or none). Any other 5xx is that of a proxy, which may have lost zico's own reply. After a request
 * that the HTTP client sent again by itself, the reply says nothing about the first one.
 */
public class HttpTraceTransport implements TraceTransport {

    private static final Logger LOG = LoggerFactory.getLogger(HttpTraceTransport.class);

    private static final String SUBMIT_AGD = "/agent/submit/agd", SUBMIT_TRC = "/agent/submit/trc";

    private final HttpHandler httpClient;

    public HttpTraceTransport(HttpHandler httpClient) {
        this.httpClient = httpClient;
    }

    /** zico has surely not stored what the request held. */
    private static class RefusedException extends ZorkaRuntimeException {
        RefusedException(String msg, Throwable cause) {
            super(msg, cause);
        }
    }

    @Override
    public Answer send(int kind, String sessionId, long traceId1, long traceId2, boolean reset,
                       byte[] body, int length, boolean sessionMayExpire) {
        try {
            String uri = kind == AGD ? SUBMIT_AGD : SUBMIT_TRC;
            HttpMessage req = HttpMessage.POST(uri, ZorkaUtil.clipArray(body, 0, length),  // TODO this is inefficient
                    HDR_ZORKA_SESSION_ID, sessionId,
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
                if (LOG.isTraceEnabled()) LOG.trace("Submitted: " + uri + " : " + ZorkaUtil.hex(traceId1, traceId2));
                return new Answer(Result.STORED, false);
            }
            if (LOG.isTraceEnabled()) {
                LOG.trace("ERROR at send(): uri=" + uri + ", status=" + res.getStatus() + ", data=" + ZorkaUtil.hex(body, length)
                    + ": " + new String(body, 0, length, Charset.defaultCharset()));
            }
            boolean refused = res.getStatus() >= 400 && res.getStatus() <= 500 && req.getSends() <= 1;
            boolean expired = res.getStatus() == 401 && sessionMayExpire;
            if (expired || res.getStatus() == 412) {
                LOG.info("Session expired. Reauthenticating ...");
                return new Answer(Result.SESSION_UNKNOWN, refused, expired);
            }
            String msg = "Server error: " + res.getStatus() + " " + uri;
            throw refused ? new RefusedException(msg, null) : new ZorkaRuntimeException(msg);
        } catch (Exception e) {
            LOG.error("Error sending trace record: " + e + ". Resetting connection.", e);
            return new Answer(Result.FAILED, e instanceof RefusedException);
        }
    }
}
