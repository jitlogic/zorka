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

import com.jitlogic.zorka.api.Tracer;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * What the {@code rsocket} Probes read from RSocket composite metadata: the route (first tag of the routing entry),
 * the Zipkin tracing entry, and the entries whose mime type is a trace context header name (rsocket-micrometer's
 * convention). Entries are a mime type (one byte {@code 0x80 | id} for a well-known type, or a length byte and an
 * ASCII name), a 24-bit content length and the content. Nothing else of the metadata is kept. Malformed metadata
 * reads as {@link #EMPTY}: no route and no context.
 */
final class RSocketMetadata {

    static final String ZIPKIN_MIME = "message/x.rsocket.tracing-zipkin.v0";
    static final String ROUTING_MIME = "message/x.rsocket.routing.v0";
    static final int ZIPKIN_ID = 0x7D;
    static final int ROUTING_ID = 0x7E;

    /** At most this many entries are read. */
    private static final int MAX_ENTRIES = 64;

    static final RSocketMetadata EMPTY = new RSocketMetadata(null, null, Collections.<String, String>emptyMap());

    private final String route;
    private final ZipkinTracingEntry zipkin;
    private final Map<String, String> headers;

    RSocketMetadata(String route, ZipkinTracingEntry zipkin, Map<String, String> headers) {
        this.route = route;
        this.zipkin = zipkin;
        this.headers = headers;
    }

    String route() {
        return route;
    }

    ZipkinTracingEntry zipkin() {
        return zipkin;
    }

    /**
     * A trace context header: from the Zipkin entry for {@code b3} and {@code x-b3-*} when there is one, else from
     * the entry named after the header.
     */
    String header(String name) {
        if (name == null) {
            return null;
        }
        String n = name.toLowerCase(Locale.ROOT);
        if (zipkin != null && (n.equals("b3") || n.startsWith("x-b3-"))) {
            return zipkin.header(n);
        }
        return headers.get(n);
    }

    /** @return true for a name of {@link Tracer#CTX_HEADERS} or a baggage header */
    static boolean contextHeader(String name) {
        return Tracer.CTX_HEADERS.contains(name) || name.startsWith(Tracer.DH_UBER_CTX);
    }

    /**
     * Reads composite metadata from the buffer's position to its limit; the buffer is not moved.
     *
     * @return what was found; {@link #EMPTY} for null, empty or malformed metadata
     */
    static RSocketMetadata parse(ByteBuffer buf) {
        if (buf == null || !buf.hasRemaining()) {
            return EMPTY;
        }
        String route = null;
        ZipkinTracingEntry zipkin = null;
        Map<String, String> headers = null;
        int p = buf.position();
        int end = buf.limit();
        int n = 0;
        while (p < end) {
            if (++n > MAX_ENTRIES) {
                break;
            }
            int first = buf.get(p++) & 0xff;
            int wellKnown = -1;
            String mime = null;
            if ((first & 0x80) != 0) {
                wellKnown = first & 0x7f;
            } else {
                int len = first + 1;
                if (p + len > end) {
                    return EMPTY;
                }
                byte[] m = new byte[len];
                for (int i = 0; i < len; i++) {
                    m[i] = buf.get(p + i);
                }
                mime = new String(m, StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT);
                p += len;
            }
            if (p + 3 > end) {
                return EMPTY;
            }
            int clen = ((buf.get(p) & 0xff) << 16) | ((buf.get(p + 1) & 0xff) << 8) | (buf.get(p + 2) & 0xff);
            p += 3;
            if (p + clen > end) {
                return EMPTY;
            }
            ByteBuffer content = slice(buf, p, clen);
            p += clen;
            if (wellKnown == ROUTING_ID || ROUTING_MIME.equals(mime)) {
                if (route == null) {
                    route = firstTag(content);
                }
            } else if (wellKnown == ZIPKIN_ID || ZIPKIN_MIME.equals(mime)) {
                if (zipkin == null) {
                    zipkin = ZipkinTracingEntry.decode(content);
                }
            } else if (mime != null && contextHeader(mime)) {
                if (headers == null) {
                    headers = new HashMap<String, String>();
                }
                if (!headers.containsKey(mime)) {
                    headers.put(mime, utf8(content));
                }
            }
        }
        return route == null && zipkin == null && headers == null ? EMPTY
            : new RSocketMetadata(route, zipkin, headers != null ? headers : Collections.<String, String>emptyMap());
    }

    /** First tag of a routing entry (length byte and UTF-8 bytes); null when there is none. */
    static String firstTag(ByteBuffer content) {
        if (content == null || !content.hasRemaining()) {
            return null;
        }
        int p = content.position();
        int len = content.get(p) & 0xff;
        if (len == 0 || p + 1 + len > content.limit()) {
            return null;
        }
        return utf8(slice(content, p + 1, len));
    }

    static String utf8(ByteBuffer b) {
        byte[] a = new byte[b.remaining()];
        b.duplicate().get(a);
        return new String(a, StandardCharsets.UTF_8);
    }

    private static ByteBuffer slice(ByteBuffer buf, int from, int len) {
        ByteBuffer d = buf.duplicate();
        d.limit(from + len);
        d.position(from);
        return d.slice();
    }
}
