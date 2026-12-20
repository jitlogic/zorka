/*
 * Copyright 2012-2020 Rafal Lewczuk <rafal.lewczuk@jitlogic.com>
 * <p/>
 * This is free software. You can redistribute it and/or modify it under the
 * terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * <p/>
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * <p/>
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <http://www.gnu.org/licenses/>.
 */
package com.jitlogic.zorka.instrument.libs;

import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.Map;

/**
 * One Zipkin tracing entry of RSocket composite metadata ({@code message/x.rsocket.tracing-zipkin.v0}, the layout of
 * rsocket-java's {@code TracingMetadataCodec}): a flags byte, an optional high half of a 128-bit trace id, the trace
 * id, the span id and an optional parent id, all big-endian {@code long}s. Ids are kept as lower-case hex, as the
 * tracer's headers carry them; {@link #header} answers the {@code b3} and {@code x-b3-*} headers the entry stands for.
 */
final class ZipkinTracingEntry {

    static final int FLAG_EXTENDED_TRACE_ID = 0x08;
    static final int FLAG_INCLUDE_PARENT_ID = 0x04;
    static final int FLAG_NOT_SAMPLED = 0x10;
    static final int FLAG_SAMPLED = 0x20;
    static final int FLAG_DEBUG = 0x40;
    static final int FLAG_IDS_SET = 0x80;

    /** Sampling decision: none, sampled, not sampled. */
    static final int UNKNOWN = 0;
    static final int SAMPLED = 1;
    static final int NOT_SAMPLED = 2;

    private final String traceId;
    private final String spanId;
    private final String parentId;
    private final int sampling;
    private final boolean debug;

    ZipkinTracingEntry(String traceId, String spanId, String parentId, int sampling, boolean debug) {
        this.traceId = traceId;
        this.spanId = spanId;
        this.parentId = parentId;
        this.sampling = sampling;
        this.debug = debug;
    }

    String traceId() {
        return traceId;
    }

    String spanId() {
        return spanId;
    }

    String parentId() {
        return parentId;
    }

    int sampling() {
        return sampling;
    }

    boolean debug() {
        return debug;
    }

    /**
     * Decodes the entry's content; {@code null} for an entry without ids or with too few bytes.
     *
     * @param buf content, read from its position to its limit (the buffer itself is not moved)
     */
    static ZipkinTracingEntry decode(ByteBuffer buf) {
        if (buf == null || buf.remaining() < 1) {
            return null;
        }
        int pos = buf.position();
        int flags = buf.get(pos) & 0xff;
        if ((flags & FLAG_IDS_SET) == 0) {
            return null;
        }
        boolean extended = (flags & FLAG_EXTENDED_TRACE_ID) != 0;
        boolean parent = (flags & FLAG_INCLUDE_PARENT_ID) != 0;
        int need = 1 + 16 + (extended ? 8 : 0) + (parent ? 8 : 0);
        if (buf.remaining() < need) {
            return null;
        }
        int p = pos + 1;
        long high = 0;
        if (extended) {
            high = buf.getLong(p);
            p += 8;
        }
        long trace = buf.getLong(p);
        long span = buf.getLong(p + 8);
        long par = parent ? buf.getLong(p + 16) : 0;
        if ((high == 0 && trace == 0) || span == 0) {
            return null;
        }
        String tid = extended ? hex(high) + hex(trace) : hex(trace);
        int sampling = (flags & FLAG_SAMPLED) != 0 ? SAMPLED : (flags & FLAG_NOT_SAMPLED) != 0 ? NOT_SAMPLED : UNKNOWN;
        return new ZipkinTracingEntry(tid, hex(span), parent && par != 0 ? hex(par) : null, sampling,
            (flags & FLAG_DEBUG) != 0);
    }

    /** @return the content of the entry: 128-bit trace id for a 32-digit id, parent id when there is one */
    byte[] encode() {
        boolean extended = traceId.length() == 32;
        boolean parent = parentId != null;
        ByteBuffer b = ByteBuffer.allocate(1 + 16 + (extended ? 8 : 0) + (parent ? 8 : 0));
        int flags = FLAG_IDS_SET;
        if (debug) {
            flags |= FLAG_DEBUG;
        } else if (sampling == SAMPLED) {
            flags |= FLAG_SAMPLED;
        } else if (sampling == NOT_SAMPLED) {
            flags |= FLAG_NOT_SAMPLED;
        }
        if (extended) {
            flags |= FLAG_EXTENDED_TRACE_ID;
        }
        if (parent) {
            flags |= FLAG_INCLUDE_PARENT_ID;
        }
        b.put((byte) flags);
        if (extended) {
            b.putLong(parseHex(traceId.substring(0, 16)));
            b.putLong(parseHex(traceId.substring(16)));
        } else {
            b.putLong(parseHex(traceId));
        }
        b.putLong(parseHex(spanId));
        if (parent) {
            b.putLong(parseHex(parentId));
        }
        return b.array();
    }

    /**
     * The value of a trace context header this entry stands for: {@code x-b3-traceid}, {@code x-b3-spanid},
     * {@code x-b3-parentspanid}, {@code x-b3-sampled}, {@code x-b3-flags} and the single {@code b3}; null for any
     * other name.
     */
    String header(String name) {
        if (name == null) {
            return null;
        }
        switch (name) {
            case "x-b3-traceid":
                return traceId;
            case "x-b3-spanid":
                return spanId;
            case "x-b3-parentspanid":
                return parentId;
            case "x-b3-sampled":
                return debug ? null : sampling == SAMPLED ? "1" : sampling == NOT_SAMPLED ? "0" : null;
            case "x-b3-flags":
                return debug ? "1" : null;
            case "b3":
                String f = debug ? "d" : sampling == SAMPLED ? "1" : sampling == NOT_SAMPLED ? "0" : null;
                return traceId + "-" + spanId + (f != null ? "-" + f + (parentId != null ? "-" + parentId : "") : "");
            default:
                return null;
        }
    }

    /**
     * Makes the entry from the trace context headers the tracer wrote, in any propagation mode: {@code x-b3-*},
     * {@code b3}, {@code traceparent} or {@code uber-trace-id}, the first one present in that order.
     *
     * @return the entry, or null when no header has parseable ids
     */
    static ZipkinTracingEntry fromHeaders(Map<String, String> h) {
        if (h == null) {
            return null;
        }
        String v = h.get("x-b3-traceid");
        if (v != null) {
            String s = h.get("x-b3-sampled");
            int sampling = "1".equals(s) || "true".equalsIgnoreCase(s) ? SAMPLED
                : "0".equals(s) || "false".equalsIgnoreCase(s) ? NOT_SAMPLED : UNKNOWN;
            return of(v, h.get("x-b3-spanid"), h.get("x-b3-parentspanid"), sampling, "1".equals(h.get("x-b3-flags")));
        }
        v = h.get("b3");
        if (v != null) {
            String[] p = v.split("-");
            if (p.length < 2) {
                return null;
            }
            String f = p.length > 2 ? p[2] : null;
            return of(p[0], p[1], p.length > 3 ? p[3] : null,
                "1".equals(f) ? SAMPLED : "0".equals(f) ? NOT_SAMPLED : UNKNOWN, "d".equals(f));
        }
        v = h.get("traceparent");
        if (v != null) {
            String[] p = v.split("-");
            if (p.length != 4 || p[3].length() != 2 || !isHex(p[3])) {
                return null;
            }
            return of(p[1], p[2], null, (Integer.parseInt(p[3], 16) & 1) != 0 ? SAMPLED : UNKNOWN, false);
        }
        v = h.get("uber-trace-id");
        if (v != null) {
            String[] p = v.split(":");
            if (p.length != 4 || p[3].isEmpty() || p[3].length() > 2 || !isHex(p[3])) {
                return null;
            }
            int f = Integer.parseInt(p[3], 16);
            String parent = p[2].isEmpty() || "0".equals(p[2]) ? null : pad(p[2], 16);
            return of(pad(p[0], p[0].length() > 16 ? 32 : 16), pad(p[1], 16), parent,
                (f & 1) != 0 ? SAMPLED : NOT_SAMPLED, (f & 2) != 0);
        }
        return null;
    }

    private static ZipkinTracingEntry of(String traceId, String spanId, String parentId, int sampling, boolean debug) {
        if (traceId == null || spanId == null || (traceId.length() != 16 && traceId.length() != 32)
            || spanId.length() != 16 || !isHex(traceId) || !isHex(spanId)) {
            return null;
        }
        String parent = parentId != null && parentId.length() == 16 && isHex(parentId) ? parentId : null;
        return new ZipkinTracingEntry(traceId.toLowerCase(Locale.ROOT), spanId.toLowerCase(Locale.ROOT),
            parent != null ? parent.toLowerCase(Locale.ROOT) : null, sampling, debug);
    }

    private static String pad(String s, int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = s.length(); i < len; i++) {
            sb.append('0');
        }
        return sb.append(s).toString();
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.digit(s.charAt(i), 16) < 0) {
                return false;
            }
        }
        return !s.isEmpty();
    }

    private static long parseHex(String s) {
        return Long.parseUnsignedLong(s, 16);
    }

    private static String hex(long v) {
        String s = Long.toHexString(v);
        return s.length() < 16 ? pad(s, 16) : s;
    }
}
