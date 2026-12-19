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

package com.jitlogic.zorka.core.spy.plugins;

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.common.tracedata.DTraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.jitlogic.zorka.core.spy.TracerLib.*;

/**
 * Trace context headers: the one place that knows how B3 (multi and single), Jaeger (Uber) and W3C contexts are
 * written to and read from header values. Used by {@link DTraceInputProcessor}, {@link DTraceOutputProcessor},
 * {@link InjectContextProcessor} and {@link LinkProcessor}.
 */
public final class TraceContextHeaders {

    private static final Logger log = LoggerFactory.getLogger(TraceContextHeaders.class);

    /** {@link #existingLink}: the carrier has no trace context header. */
    public static final String NO_CONTEXT = null;

    /** {@link #existingLink}: the carrier has a trace context header that cannot be parsed. */
    public static final String UNPARSEABLE = "";

    public final static Pattern RE_HEX64  = Pattern.compile("([0-9a-fA-F]{16})");
    public final static Pattern RE_HEX128 = Pattern.compile("([0-9a-fA-F]{16})([0-9a-fA-F]{16})");
    public final static Pattern RE_B3_64 = Pattern.compile("([0-9a-fA-F]{16})-([0-9a-fA-F]{16})-(?:([01d])(?:-([0-9a-fA-F]{16}))?)?");
    public final static Pattern RE_B3_128 = Pattern.compile("([0-9a-fA-F]{32})-([0-9a-fA-F]{16})-(?:([01d])(?:-([0-9a-fA-F]{16}))?)?");
    public final static Pattern RE_JG_64 = Pattern.compile("([0-9a-fA-F]{16}):([0-9a-fA-F]{16}):([0-9a-fA-F]{16}):([0-9a-fA-F]{2})");
    public final static Pattern RE_JG_128 = Pattern.compile("([0-9a-fA-F]{32}):([0-9a-fA-F]{16}):([0-9a-fA-F]{16}):([0-9a-fA-F]{2})");
    public final static Pattern RE_W3 = Pattern.compile("([0-9a-fA-F]{2})-([0-9a-fA-F]{32})-([0-9a-fA-F]{16})-([0-9a-fA-F]{2})");

    /** Ids of a single {@code b3} header for a link: sampling state and parent are optional and not checked. */
    private final static Pattern RE_B3_IDS = Pattern.compile("([0-9a-fA-F]{32}|[0-9a-fA-F]{16})-([0-9a-fA-F]{16})(?:-.*)?");

    /** Ids of an {@code uber-trace-id} for a link: ids may lack leading zeros, any parent, one- or two-digit flags. */
    private final static Pattern RE_JG_IDS = Pattern.compile("([0-9a-fA-F]{1,32}):([0-9a-fA-F]{1,16}):[0-9a-fA-F]{1,16}:[0-9a-fA-F]{1,2}");

    private TraceContextHeaders() {
    }

    // ---- Output --------------------------------------------------------------------------------------------

    /**
     * Makes the context of an outbound call: a child of {@code parent} with a new span id.
     *
     * @param delFlags flags removed from the parent's flags
     * @param addFlags flags added (a span kind among them)
     */
    public static DTraceContext childContext(DTraceContext parent, int delFlags, int addFlags) {
        DTraceContext ds = new DTraceContext(parent);
        ds.setTstart(System.currentTimeMillis());
        ds.setParentId(ds.getSpanId());
        ds.setSpanId(ThreadLocalRandom.current().nextLong());
        ds.setFlags((ds.getFlags() & ~delFlags) | addFlags);
        return ds;
    }

    /** Writes the headers of the propagation mode of the context's flags into {@code out}. */
    public static void format(DTraceContext ds, Map<String, Object> out) {
        int flags = ds.getFlags();
        switch (flags & DFM_MASK) {
            case DFM_ZIPKIN:
                if (0 != (flags & F_B3_HDR)) {
                    formatZipkinB3(ds, out);
                } else {
                    formatZipkin(ds, out);
                }
                break;
            case DJM_JAEGER:
                formatJaeger(ds, out);
                break;
            case DFM_W3C:
                formatW3(ds, out);
                break;
        }
    }

    private static void formatZipkin(DTraceContext ds, Map<String, Object> out) {
        out.put(DH_B3_TRACEID, ds.getTraceIdHex());
        out.put(DH_B3_SPANID, ds.getSpanIdHex());
        out.put(DH_B3_PARENTID, ds.getParentIdHex());
        int flags = ds.getFlags();
        if (0 != (flags & F_SAMPLE)) out.put(DH_B3_SAMPLED, "1");
        if (0 != (flags & F_DROP)) out.put(DH_B3_SAMPLED, "0");
        if (0 != (flags & F_DEBUG)) out.put(DH_B3_FLAGS, "1");
    }

    private static void formatZipkinB3(DTraceContext ds, Map<String, Object> out) {
        int flags = ds.getFlags();
        if (0 != (flags & F_DROP)) {
            out.put(DH_B3, "0");
        } else {
            String f = (0 != (flags & F_SAMPLE)) ? "1" : (0 != (flags & F_DEBUG)) ? "d" : "0";
            out.put(DH_B3, ds.getTraceIdHex() + "-" + ds.getParentIdHex() + "-" + f + "-" + ds.getSpanIdHex());
        }
    }

    private static void formatJaeger(DTraceContext ds, Map<String, Object> out) {
        out.put(DH_UBER_TID, ds.getTraceIdHex() + ":" + ds.getSpanIdHex() + ":" + ds.getParentId() + ":" +
                String.format("%02x", (ds.getFlags() & 0xff) | (0 != (ds.getFlags() & F_DEBUG) ? 0x02 : 0x00)));
        for (Map.Entry<String, String> e : ds.getBaggage().entrySet()) {
            out.put(DH_UBER_CTX + e.getKey(), e.getValue());
        }
    }

    private static void formatW3(DTraceContext ds, Map<String, Object> out) {
        String s = "00-" + ds.getTraceIdHex() + "-" + ds.getParentIdHex() + "-" + String.format("%02x", ds.getFlags() & 0xff);
        out.put(DH_W3_TRACEPARENT, s);
        if (ds.getTraceState() != null) out.put(DH_W3_TRACESTATE, ds.getTraceState());
    }

    // ---- Input ---------------------------------------------------------------------------------------------

    public static DTraceContext dtrace(String tidStr, String sidStr, String pidStr, int flags) {
        long traceId1 = 0, traceId2 = 0;
        if (tidStr != null) {
            Matcher tidMatch = RE_HEX128.matcher(tidStr);
            if (tidMatch.matches()) {
                traceId1 = new BigInteger(tidMatch.group(1), 16).longValue(); // TODO do not use BigInteger here
                traceId2 = new BigInteger(tidMatch.group(2), 16).longValue();
            } else {
                tidMatch = RE_HEX64.matcher(tidStr);
                if (tidMatch.matches()) {
                    traceId1 = new BigInteger(tidMatch.group(1), 16).longValue();
                }
            }
        }

        long spanId = 0;
        if (sidStr != null) {
            Matcher sidMatch = RE_HEX64.matcher(sidStr);
            if (sidMatch.matches()) {
                spanId = new BigInteger(sidMatch.group(1), 16).longValue();
            }
        }

        long parentId = 0;
        if (pidStr != null) {
            Matcher pidMatch = RE_HEX64.matcher(pidStr);
            if (pidMatch.matches()) {
                parentId = new BigInteger(pidMatch.group(1), 16).longValue();
            }
        }

        if (traceId1 == 0) {
            log.warn("Incomplete trace context headers (zipkin, multiheader)");
            return null;
        }

        return new DTraceContext(traceId1, traceId2, parentId, spanId, System.currentTimeMillis(), flags);
    }

    public static DTraceContext dropTrace() {
        return new DTraceContext(0, 0, 0, 0, 0, F_DROP);
    }

    /** Parses the standard zipkin context (bunch of headers); any argument may be null. */
    public static DTraceContext parseZipkin(String tidStr, String sidStr, String pidStr, String smpStr, String flgStr) {
        int flags = DFM_ZIPKIN;
        if ("true".equalsIgnoreCase(smpStr) || "1".equalsIgnoreCase(smpStr)) flags |= F_SAMPLE;
        if ("false".equalsIgnoreCase(smpStr) || "0".equalsIgnoreCase(smpStr)) flags |= F_DROP;
        if ("true".equalsIgnoreCase(flgStr) || "1".equalsIgnoreCase(flgStr)) flags |= F_SAMPLE | F_DEBUG;

        return dtrace(tidStr, sidStr, pidStr, flags);
    }

    /** Parses the value of the single {@code b3} header; null when it is absent or unparseable. */
    public static DTraceContext parseZipkinB3(String b3Str) {
        if (b3Str != null) {
            Matcher m = RE_B3_128.matcher(b3Str);
            if (!m.matches()) m = RE_B3_64.matcher(b3Str);

            if (m.matches()) {
                int flags = DFM_ZIPKIN | F_B3_HDR;
                if ("1".equals(m.group(3))) flags |= F_SAMPLE;
                if ("0".equals(m.group(3))) flags |= F_DROP;
                if ("d".equals(m.group(3))) flags |= F_SAMPLE | F_DEBUG;
                return dtrace(m.group(1), m.group(2), m.group(4), flags);
            } else if ("0".equals(b3Str)) {
                return dropTrace();
            }
        }
        return null;
    }

    /** Parses the value of {@code uber-trace-id} (without baggage); null when unparseable. */
    public static DTraceContext parseJaeger(String uberStr) {
        if (uberStr != null) {
            Matcher m = RE_JG_128.matcher(uberStr);
            if (!m.matches()) m = RE_JG_64.matcher(uberStr);

            if (m.matches()) {
                int f = Integer.parseInt(m.group(4), 16);
                int flags = DJM_JAEGER | ((0 != (f & 1)) ? F_SAMPLE : F_DROP);
                if (0 != (f & 2)) flags |= F_DEBUG;
                return dtrace(m.group(1), m.group(2), m.group(3), flags);
            }
        }

        log.warn("Cannot parse jaeger context ctx: " + uberStr);
        return null;
    }

    /** Parses the value of {@code traceparent} (and {@code tracestate}, may be null); null when unparseable. */
    public static DTraceContext parseW3(String pidStr, String traceState) {
        if (pidStr != null) {
            Matcher m = RE_W3.matcher(pidStr);
            if (m.matches()) {
                int flags = DFM_W3C;
                int f = Integer.parseInt(m.group(4), 16);
                if (0 != (f & 0x01)) flags |= F_SAMPLE;
                DTraceContext ds = dtrace(m.group(2), null, m.group(3), flags);
                if (ds != null) {
                    ds.setTraceState(traceState);
                    ds.setSpanId(ThreadLocalRandom.current().nextLong());
                }
                return ds;
            }
        }

        log.warn("Cannot parse w3c context ctx: " + pidStr);
        return null;
    }

    // ---- Existing context of a carrier -----------------------------------------------------------------------

    /**
     * Finds the trace context a carrier already holds. Looks at {@code traceparent}, {@code b3},
     * {@code x-b3-traceid} and {@code uber-trace-id}, in that order; the first one present is the context. Only its
     * two ids must parse, so the matching is more lenient than that of inbound headers.
     *
     * @param access  reads the carrier's headers
     * @param carrier the carrier
     * @return {@link #NO_CONTEXT} when no such header is present; {@link #UNPARSEABLE} when one is but has no
     * parseable ids; otherwise {@code <traceId>-<spanId>} in lower case, ready to be a link
     */
    public static String existingLink(CarrierAccess access, Object carrier) {
        String v = access.get(carrier, DH_W3_TRACEPARENT);
        if (v != null) {
            Matcher m = RE_W3.matcher(v);
            return m.matches() ? link(m.group(2), m.group(3)) : UNPARSEABLE;
        }

        v = access.get(carrier, DH_B3);
        if (v != null) {
            Matcher m = RE_B3_IDS.matcher(v);
            return m.matches() ? link(m.group(1), m.group(2)) : UNPARSEABLE;
        }

        v = access.get(carrier, DH_B3_TRACEID);
        if (v != null) {
            String sid = access.get(carrier, DH_B3_SPANID);
            if (sid != null && (RE_HEX128.matcher(v).matches() || RE_HEX64.matcher(v).matches())
                    && RE_HEX64.matcher(sid).matches()) {
                return link(v, sid);
            }
            return UNPARSEABLE;
        }

        v = access.get(carrier, DH_UBER_TID);
        if (v != null) {
            Matcher m = RE_JG_IDS.matcher(v);
            return m.matches() ? link(m.group(1), m.group(2)) : UNPARSEABLE;
        }

        return NO_CONTEXT;
    }

    private static String link(String traceId, String spanId) {
        return traceId.toLowerCase(Locale.ROOT) + "-" + spanId.toLowerCase(Locale.ROOT);
    }
}
