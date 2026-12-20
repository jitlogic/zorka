package com.jitlogic.zorka.instrument.libs;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/** Composite metadata reader and Zipkin tracing entry codec of the {@code libs/rsocket} Module. */
public class RSocketMetadataUnitTest {

    static final String T64 = "8448eb211c80319c";
    static final String T128 = "0af7651916cd43dd8448eb211c80319c";
    static final String S = "b7ad6b7169203331";
    static final String P = "00f067aa0ba902b7";

    /** One composite entry: well-known id ({@code id >= 0}) or custom mime type. */
    static void entry(ByteArrayOutputStream out, int id, String mime, byte[] content) {
        if (id >= 0) {
            out.write(0x80 | id);
        } else {
            byte[] m = mime.getBytes(StandardCharsets.US_ASCII);
            out.write(m.length - 1);
            out.write(m, 0, m.length);
        }
        out.write(content.length >> 16);
        out.write(content.length >> 8);
        out.write(content.length);
        out.write(content, 0, content.length);
    }

    static byte[] routing(String route) {
        byte[] r = route.getBytes(StandardCharsets.UTF_8);
        byte[] b = new byte[r.length + 1];
        b[0] = (byte) r.length;
        System.arraycopy(r, 0, b, 1, r.length);
        return b;
    }

    /** A Zipkin entry as rsocket-java's TracingMetadataCodec writes it. */
    static byte[] zipkin(int flags, long high, long trace, long span, long parent) {
        ByteBuffer b = ByteBuffer.allocate(33);
        b.put((byte) flags);
        if ((flags & 0x08) != 0) {
            b.putLong(high);
        }
        b.putLong(trace).putLong(span);
        if ((flags & 0x04) != 0) {
            b.putLong(parent);
        }
        return Arrays.copyOf(b.array(), b.position());
    }

    private static long hex(String s) {
        return Long.parseUnsignedLong(s, 16);
    }

    @Test
    public void aZipkinEntryOfTracingMetadataCodecDecodesWith64And128BitIdsParentAndFlags() {
        ZipkinTracingEntry z = ZipkinTracingEntry.decode(ByteBuffer.wrap(zipkin(0x80 | 0x20, 0, hex(T64), hex(S), 0)));
        assertEquals(T64, z.traceId());
        assertEquals(S, z.spanId());
        assertNull(z.parentId());
        assertEquals("1", z.header("x-b3-sampled"));
        assertEquals(T64 + "-" + S + "-1", z.header("b3"));

        z = ZipkinTracingEntry.decode(ByteBuffer.wrap(zipkin(0x80 | 0x08 | 0x04 | 0x10,
            hex(T128.substring(0, 16)), hex(T128.substring(16)), hex(S), hex(P))));
        assertEquals(T128, z.header("x-b3-traceid"));
        assertEquals(P, z.header("x-b3-parentspanid"));
        assertEquals("0", z.header("x-b3-sampled"));
        assertEquals(T128 + "-" + S + "-0-" + P, z.header("b3"));

        z = ZipkinTracingEntry.decode(ByteBuffer.wrap(zipkin(0x80 | 0x40, 0, hex(T64), hex(S), 0)));
        assertEquals("1", z.header("x-b3-flags"));
        assertNull(z.header("x-b3-sampled"));
    }

    @Test
    public void encodeWritesWhatTracingMetadataCodecWrites() {
        assertArrayEquals(zipkin(0x80 | 0x08 | 0x04 | 0x20, hex(T128.substring(0, 16)), hex(T128.substring(16)),
            hex(S), hex(P)), new ZipkinTracingEntry(T128, S, P, ZipkinTracingEntry.SAMPLED, false).encode());
        assertArrayEquals(zipkin(0x80, 0, hex(T64), hex(S), 0),
            new ZipkinTracingEntry(T64, S, null, ZipkinTracingEntry.UNKNOWN, false).encode());
    }

    @Test
    public void entriesWithoutIdsOrTruncatedAreNoContext() {
        assertNull(ZipkinTracingEntry.decode(ByteBuffer.wrap(new byte[]{0x20})));
        assertNull(ZipkinTracingEntry.decode(ByteBuffer.wrap(Arrays.copyOf(zipkin(0x84, 0, 1, 2, 3), 20))));
        assertNull(ZipkinTracingEntry.decode(ByteBuffer.allocate(0)));
    }

    @Test
    public void theEntryIsMadeFromTheHeadersOfEveryPropagationMode() {
        Map<String, String> h = new HashMap<String, String>();
        h.put("traceparent", "00-" + T128 + "-" + S + "-01");
        ZipkinTracingEntry z = ZipkinTracingEntry.fromHeaders(h);
        assertEquals(T128, z.traceId());
        assertEquals(S, z.spanId());
        assertEquals(ZipkinTracingEntry.SAMPLED, z.sampling());

        h.clear();
        h.put("x-b3-traceid", T64);
        h.put("x-b3-spanid", S);
        h.put("x-b3-parentspanid", P);
        h.put("x-b3-sampled", "1");
        z = ZipkinTracingEntry.fromHeaders(h);
        assertEquals(T64 + "-" + S + "-1-" + P, z.header("b3"));

        h.clear();
        h.put("b3", T64 + "-" + S + "-d");
        assertEquals(true, ZipkinTracingEntry.fromHeaders(h).debug());

        h.clear();
        h.put("uber-trace-id", "1c80319c:69203331:0:1");
        z = ZipkinTracingEntry.fromHeaders(h);
        assertEquals("000000001c80319c", z.traceId());
        assertEquals("0000000069203331", z.spanId());
        assertNull(z.parentId());

        h.clear();
        h.put("traceparent", "garbage");
        assertNull(ZipkinTracingEntry.fromHeaders(h));
        assertNull(ZipkinTracingEntry.fromHeaders(new HashMap<String, String>()));
    }

    @Test
    public void routeZipkinAndHeaderEntriesAreReadByWellKnownIdOrMimeName() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        entry(out, RSocketMetadata.ROUTING_ID, null, routing("echo"));
        entry(out, -1, "text/plain", "secret".getBytes(StandardCharsets.UTF_8));
        entry(out, RSocketMetadata.ZIPKIN_ID, null, zipkin(0xA0, 0, hex(T64), hex(S), 0));
        entry(out, -1, "traceparent", ("00-" + T128 + "-" + S + "-01").getBytes(StandardCharsets.UTF_8));
        RSocketMetadata md = RSocketMetadata.parse(ByteBuffer.wrap(out.toByteArray()));

        assertEquals("echo", md.route());
        assertEquals(T64, md.header("x-b3-traceid"));
        assertEquals("00-" + T128 + "-" + S + "-01", md.header("traceparent"));
        assertNull(md.header("text/plain"));

        out = new ByteArrayOutputStream();
        entry(out, -1, RSocketMetadata.ROUTING_MIME, routing("log"));
        entry(out, -1, RSocketMetadata.ZIPKIN_MIME, zipkin(0x80, 0, hex(T64), hex(S), 0));
        md = RSocketMetadata.parse(ByteBuffer.wrap(out.toByteArray()));
        assertEquals("log", md.route());
        assertEquals(S, md.header("x-b3-spanid"));
    }

    @Test
    public void truncatedOrNonCompositeMetadataHasNoRouteAndNoContext() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        entry(out, RSocketMetadata.ROUTING_ID, null, routing("echo"));
        entry(out, RSocketMetadata.ZIPKIN_ID, null, zipkin(0xA0, 0, hex(T64), hex(S), 0));
        byte[] whole = out.toByteArray();

        assertSame(RSocketMetadata.EMPTY, RSocketMetadata.parse(ByteBuffer.wrap(Arrays.copyOf(whole, whole.length - 3))));
        assertSame(RSocketMetadata.EMPTY, RSocketMetadata.parse(ByteBuffer.wrap(routing("echo"))));
        assertSame(RSocketMetadata.EMPTY, RSocketMetadata.parse(null));
        assertNull(RSocketMetadata.EMPTY.header("b3"));
    }

    @Test
    public void theBufferIsReadFromItsPositionAndNotMoved() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x55);
        entry(out, RSocketMetadata.ROUTING_ID, null, routing("echo"));
        ByteBuffer b = ByteBuffer.wrap(out.toByteArray());
        b.position(1);
        assertEquals("echo", RSocketMetadata.parse(b).route());
        assertEquals(1, b.position());
    }
}
