package org.springframework.messaging.rsocket;

import org.springframework.util.MimeType;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Test access to the package-private fake {@link MetadataEncoder}. */
public final class Encoders {

    private Encoders() {
    }

    /** A composite encoder with a route and entries (mime type to UTF-8 value, or a byte array). */
    public static Object composite(String route, Map<String, Object> entries) {
        MetadataEncoder e = new MetadataEncoder(MimeType.valueOf("message/x.rsocket.composite-metadata.v0"));
        e.route(route);
        if (entries != null) {
            for (Map.Entry<String, Object> x : entries.entrySet()) {
                Object v = x.getValue();
                e.metadata(v instanceof String ? ((String) v).getBytes(StandardCharsets.UTF_8) : v,
                    MimeType.valueOf(x.getKey()));
            }
        }
        return e;
    }

    public static byte[] encode(Object encoder) {
        return ((MetadataEncoder) encoder).encode();
    }
}
