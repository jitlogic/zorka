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
import com.jitlogic.zorka.common.util.ZorkaUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Function;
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
    /**
     * {@code uber-trace-id}: {@code <traceId>:<spanId>:<parentId>:<flags>}. Ids may lack leading zeros (trace id 1–32
     * digits, span id and parent 1–16); parent {@code 0} means none; flags have one or two digits. A separator may be
     * URL-encoded ({@code %3A}, either case), as the Jaeger Java client writes it over HTTP.
     */
    public final static Pattern RE_JG = Pattern.compile("([0-9a-fA-F]{1,32})(?::|%3[Aa])([0-9a-fA-F]{1,16})(?::|%3[Aa])([0-9a-fA-F]{1,16})(?::|%3[Aa])([0-9a-fA-F]{1,2})");
    public final static Pattern RE_W3 = Pattern.compile("([0-9a-fA-F]{2})-([0-9a-fA-F]{32})-([0-9a-fA-F]{16})-([0-9a-fA-F]{2})");

    /** Ids of a single {@code b3} header for a link: sampling state and parent are optional and not checked. */
    private final static Pattern RE_B3_IDS = Pattern.compile("([0-9a-fA-F]{32}|[0-9a-fA-F]{16})-([0-9a-fA-F]{16})(?:-.*)?");

    private TraceContextHeaders() {
    }

    /** False for a context without a trace id: a dropped one ({@link #dropTrace}), which writes no header with ids. */
    public static boolean hasTraceId(DTraceContext ds) {
        return ds.getTraceId1() != 0 || ds.getTraceId2() != 0;
    }

    // ---- Output --------------------------------------------------------------------------------------------

    /**
     * Makes the context of an outbound call: a child of {@code parent} with a new span id.
     *
     * @param delFlags flags removed from the parent's flags
     * @param addFlags flags added; a span kind among them replaces the parent's kind, without one the parent's
     *                 kind stays
     */
    public static DTraceContext childContext(DTraceContext parent, int delFlags, int addFlags) {
        DTraceContext ds = new DTraceContext(parent);
        ds.setTstart(System.currentTimeMillis());
        ds.setParentId(ds.getSpanId());
        ds.setSpanId(ThreadLocalRandom.current().nextLong());
        int flags = ds.getFlags() & ~delFlags;
        if (0 != (addFlags & DFK_MASK)) flags &= ~DFK_MASK;
        ds.setFlags(flags | addFlags);
        return ds;
    }

    /**
     * Writes the headers of the propagation mode of the context's flags into {@code out}. The context is the one of
     * the outbound call: its span id is the client Span, which is what a receiver takes as its parent.
     */
    public static void format(DTraceContext ds, Map<String, Object> out) {
        formatOwn(ds, ds.getFlags(), out);
    }

    /**
     * Writes the headers of a Span's own context into {@code out}: its span id as the span id of the headers, its
     * parent as their parent. A context without a trace id ({@link #hasTraceId}) has no ids to pass on: nothing is
     * written for it, except {@code b3: 0} in the single-header form.
     *
     * @param mode propagation mode ({@code DFM_*}); with {@code DFM_ZIPKIN} the context's {@code F_B3_HDR} flag
     *             chooses the single {@code b3} header
     */
    public static void formatOwn(DTraceContext ds, int mode, Map<String, Object> out) {
        if (!hasTraceId(ds)) { // dropped: no ids to pass on, only the single b3 header can say so
            if ((mode & DFM_MASK) == DFM_ZIPKIN && 0 != (ds.getFlags() & F_B3_HDR)) out.put(DH_B3, "0");
            return;
        }
        String parent = ds.getParentIdHex();
        switch (mode & DFM_MASK) {
            case DFM_ZIPKIN:
                if (0 != (ds.getFlags() & F_B3_HDR)) {
                    out.put(DH_B3, b3(ds, ds.getSpanIdHex(), parent));
                } else {
                    zipkin(ds, ds.getSpanIdHex(), parent, out);
                }
                break;
            case DJM_JAEGER:
                jaeger(ds, ds.getSpanIdHex(), parent != null ? parent : "0", out);
                break;
            case DFM_W3C:
                w3(ds, ds.getSpanIdHex(), out);
                break;
        }
    }

    private static void zipkin(DTraceContext ds, String spanId, String parentId, Map<String, Object> out) {
        out.put(DH_B3_TRACEID, ds.getTraceIdHex());
        out.put(DH_B3_SPANID, spanId);
        out.put(DH_B3_PARENTID, parentId);
        int flags = ds.getFlags();
        if (0 != (flags & F_SAMPLE)) out.put(DH_B3_SAMPLED, "1");
        if (0 != (flags & F_DROP)) out.put(DH_B3_SAMPLED, "0");
        if (0 != (flags & F_DEBUG)) out.put(DH_B3_FLAGS, "1");
    }

    private static String b3(DTraceContext ds, String spanId, String parentId) {
        int flags = ds.getFlags();
        if (0 != (flags & F_DROP)) {
            return "0";
        }
        String f = (0 != (flags & F_SAMPLE)) ? "1" : (0 != (flags & F_DEBUG)) ? "d" : "0";
        return ds.getTraceIdHex() + "-" + spanId + "-" + f + (parentId != null ? "-" + parentId : "");
    }

    private static void jaeger(DTraceContext ds, String spanId, String parentId, Map<String, Object> out) {
        out.put(DH_UBER_TID, ds.getTraceIdHex() + ":" + spanId + ":" + parentId + ":" +
                ZorkaUtil.hexByte((ds.getFlags() & 0xff) | (0 != (ds.getFlags() & F_DEBUG) ? 0x02 : 0x00)));
        if (ds.hasBaggage()) {
            for (Map.Entry<String, String> e : ds.getBaggage().entrySet()) {
                out.put(DH_UBER_CTX + e.getKey(), e.getValue());
            }
        }
    }

    private static void w3(DTraceContext ds, String spanId, Map<String, Object> out) {
        // traceparent has a 32-digit trace id even when the lower half is zero: getTraceIdHex() would give 16 digits
        String s = "00-" + ZorkaUtil.hex(ds.getTraceId1(), ds.getTraceId2()) + "-" + spanId + "-" +
                ZorkaUtil.hexByte(ds.getFlags());
        out.put(DH_W3_TRACEPARENT, s);
        if (ds.getTraceState() != null) out.put(DH_W3_TRACESTATE, ds.getTraceState());
    }

    /**
     * Writes a trace context into a carrier, never replacing a header the application set. A carrier that has a
     * context already is left as it is.
     *
     * @param headers fills in the headers to write; called only when the carrier has no context
     * @return the carrier's existing context as a link ({@code <traceId>-<spanId>}), or null when it had none (the
     * headers were written) or an unparseable one
     * @throws RuntimeException whatever the carrier throws: the caller skips the carrier
     */
    public static String inject(CarrierAccess access, Object carrier, Consumer<Map<String, Object>> headers) {
        String existing = existingLink(access, carrier);
        if (existing == NO_CONTEXT) {
            Map<String, Object> h = new LinkedHashMap<String, Object>();
            headers.accept(h);
            for (Map.Entry<String, Object> e : h.entrySet()) {
                // never replace a header the application set (x-b3-sampled, tracestate, baggage, ...)
                if (e.getValue() != null && access.get(carrier, e.getKey()) == null) {
                    access.set(carrier, e.getKey(), e.getValue().toString());
                }
            }
            return null;
        }
        return existing.isEmpty() ? null : existing;
    }

    // ---- Input ---------------------------------------------------------------------------------------------

    /**
     * Makes a context of ids in hex: the trace id has 16 or 32 ASCII hex digits, the span and parent ids 16. An id
     * that is null or not such a value is 0; null when the trace id is.
     */
    public static DTraceContext dtrace(String tidStr, String sidStr, String pidStr, int flags) {
        long traceId1 = 0, traceId2 = 0;
        if (tidStr != null) {
            if (isHex(tidStr, 32)) {
                traceId1 = hexValue(tidStr, 0);
                traceId2 = hexValue(tidStr, 16);
            } else if (isHex(tidStr, 16)) {
                traceId1 = hexValue(tidStr, 0);
            }
        }

        long spanId = sidStr != null && isHex(sidStr, 16) ? hexValue(sidStr, 0) : 0;
        long parentId = pidStr != null && isHex(pidStr, 16) ? hexValue(pidStr, 0) : 0;

        // a 64-bit id padded to 128 bits has a zero upper half (traceId1) and is a valid id
        if (traceId1 == 0 && traceId2 == 0) {
            log.warn("Incomplete trace context headers (zipkin, multiheader)");
            return null;
        }

        return new DTraceContext(traceId1, traceId2, parentId, spanId, System.currentTimeMillis(), flags);
    }

    /** True for {@code len} ASCII hex digits ({@code Character.digit} takes other digits too). */
    private static boolean isHex(String s, int len) {
        if (s.length() != len) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            if (hexDigit(s.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    /** The value of the 16 hex digits of {@code s} at {@code from}, checked by {@link #isHex}. */
    private static long hexValue(String s, int from) {
        long v = 0;
        for (int i = from; i < from + 16; i++) {
            v = v << 4 | hexDigit(s.charAt(i));
        }
        return v;
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        return c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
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

    /**
     * Parses the value of {@code uber-trace-id} (without baggage); null when unparseable. Ids may lack leading zeros
     * (they are padded here, as Jaeger clients write them unpadded); parent {@code 0} means none; flags have one or
     * two digits; separators may be URL-encoded ({@code %3A}), as the Jaeger Java client writes them over HTTP.
     */
    public static DTraceContext parseJaeger(String uberStr) {
        if (uberStr != null) {
            Matcher m = RE_JG.matcher(uberStr);

            if (m.matches()) {
                int f = Integer.parseInt(m.group(4), 16);
                int flags = DJM_JAEGER | ((0 != (f & 1)) ? F_SAMPLE : F_DROP);
                if (0 != (f & 2)) flags |= F_DEBUG;
                String traceId = m.group(1);
                return dtrace(pad(traceId, traceId.length() <= 16 ? 16 : 32), pad(m.group(2), 16),
                        pad(m.group(3), 16), flags);
            }
        }

        log.warn("Cannot parse jaeger context ctx: " + uberStr);
        return null;
    }

    /** Left-pads a hex id with zeros to {@code len} digits. */
    private static String pad(String hex, int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = hex.length(); i < len; i++) sb.append('0');
        return sb.append(hex).toString();
    }

    /**
     * Parses the value of {@code traceparent} (and {@code tracestate}, may be null): the span id is the header's
     * parent-id field (the remote Span); null when unparseable.
     */
    public static DTraceContext parseW3(String pidStr, String traceState) {
        if (pidStr != null) {
            Matcher m = RE_W3.matcher(pidStr);
            if (m.matches()) {
                int flags = DFM_W3C;
                int f = Integer.parseInt(m.group(4), 16);
                if (0 != (f & 0x01)) flags |= F_SAMPLE;
                DTraceContext ds = dtrace(m.group(2), m.group(3), null, flags);
                if (ds != null) {
                    ds.setTraceState(traceState);
                }
                return ds;
            }
        }

        log.warn("Cannot parse w3c context ctx: " + pidStr);
        return null;
    }

    /**
     * Parses the trace context of an inbound call: the first of {@code x-b3-traceid} (with the other
     * {@code x-b3-*}), {@code b3}, {@code uber-trace-id} (with baggage) and {@code traceparent} (with
     * {@code tracestate}) present.
     *
     * @param headers reads a header by its lower-case name (null when absent)
     * @param baggage source of the {@code uberctx-*} baggage entries, or null for none
     * @return the remote Span's own context ({@code spanId} is the remote span id), or null when there is none or
     * it cannot be parsed
     */
    public static DTraceContext parseInbound(Function<String, String> headers, Map<String, ?> baggage) {
        String v = headers.apply(DH_B3_TRACEID);
        if (v != null) {
            return parseZipkin(v, headers.apply(DH_B3_SPANID), headers.apply(DH_B3_PARENTID),
                    headers.apply(DH_B3_SAMPLED), headers.apply(DH_B3_FLAGS));
        }
        v = headers.apply(DH_B3);
        if (v != null) {
            return parseZipkinB3(v);
        }
        v = headers.apply(DH_UBER_TID);
        if (v != null) {
            DTraceContext ds = parseJaeger(v);
            if (ds != null && baggage != null) {
                for (Map.Entry<String, ?> e : baggage.entrySet()) {
                    String k = e.getKey();
                    if (k != null && k.startsWith(DH_UBER_CTX) && e.getValue() != null) {
                        ds.getBaggage().put(k.substring(DH_UBER_CTX.length()), e.getValue().toString());
                    }
                }
            }
            return ds;
        }
        v = headers.apply(DH_W3_TRACEPARENT);
        if (v != null) {
            return parseW3(v, headers.apply(DH_W3_TRACESTATE));
        }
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
            Matcher m = RE_JG.matcher(v);
            return m.matches() ? link(m.group(1), m.group(2)) : UNPARSEABLE;
        }

        return NO_CONTEXT;
    }

    private static String link(String traceId, String spanId) {
        return traceId.toLowerCase(Locale.ROOT) + "-" + spanId.toLowerCase(Locale.ROOT);
    }
}
