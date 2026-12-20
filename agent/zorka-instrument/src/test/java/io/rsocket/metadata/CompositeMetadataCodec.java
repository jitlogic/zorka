package io.rsocket.metadata;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Fake of rsocket-core's {@code CompositeMetadataCodec} and {@code TaggingMetadataCodec}: the byte layout of composite
 * metadata entries (well-known mime ids for routing and Zipkin tracing) and of routing tags.
 */
public final class CompositeMetadataCodec {

    public static final String ROUTING = "message/x.rsocket.routing.v0";
    public static final String TRACING_ZIPKIN = "message/x.rsocket.tracing-zipkin.v0";
    public static final String COMPOSITE = "message/x.rsocket.composite-metadata.v0";

    private CompositeMetadataCodec() {
    }

    public static void encodeAndAddMetadata(ByteArrayOutputStream out, String mimeType, byte[] content) {
        if (ROUTING.equals(mimeType)) {
            out.write(0x7E | 0x80);
        } else if (TRACING_ZIPKIN.equals(mimeType)) {
            out.write(0x7D | 0x80);
        } else {
            byte[] m = mimeType.getBytes(StandardCharsets.US_ASCII);
            out.write(m.length - 1);
            out.write(m, 0, m.length);
        }
        out.write((content.length >> 16) & 0xff);
        out.write((content.length >> 8) & 0xff);
        out.write(content.length & 0xff);
        out.write(content, 0, content.length);
    }

    public static byte[] routing(String route) {
        byte[] r = route.getBytes(StandardCharsets.UTF_8);
        byte[] ret = new byte[r.length + 1];
        ret[0] = (byte) r.length;
        System.arraycopy(r, 0, ret, 1, r.length);
        return ret;
    }
}
