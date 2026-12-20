package org.springframework.messaging.rsocket;

import io.rsocket.metadata.CompositeMetadataCodec;
import org.springframework.util.MimeType;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Fake of Spring's {@code MetadataEncoder} (spring-messaging 6.0/7.1): the fields the {@code rsocket} Probes read,
 * the public {@code metadata(Object, MimeType)} they call, and the private {@code encodeEntries(List)} that
 * {@code encode()} runs at subscription (on the field's list, or on a new list of resolved asynchronous values).
 */
final class MetadataEncoder {

    private final MimeType metadataMimeType;
    private final boolean isComposite;
    private String route;
    private final List<MetadataEntry> metadataEntries = new ArrayList<MetadataEntry>(4);
    private boolean hasAsyncValues;

    MetadataEncoder(MimeType metadataMimeType) {
        this.metadataMimeType = metadataMimeType;
        this.isComposite = metadataMimeType.toString().equals(CompositeMetadataCodec.COMPOSITE);
    }

    public MetadataEncoder route(String route) {
        this.route = route;
        return this;
    }

    public MetadataEncoder metadata(Object metadata, MimeType mimeType) {
        if (isComposite && mimeType == null) {
            throw new IllegalArgumentException("MimeType is required for composite metadata entries.");
        }
        this.metadataEntries.add(new MetadataEntry(metadata, mimeType != null ? mimeType : metadataMimeType));
        return this;
    }

    MetadataEncoder asyncValues() {
        this.hasAsyncValues = true;
        return this;
    }

    byte[] encode() {
        return hasAsyncValues ? encodeEntries(new ArrayList<MetadataEntry>(metadataEntries))
            : encodeEntries(this.metadataEntries);
    }

    private byte[] encodeEntries(List<MetadataEntry> entries) {
        if (isComposite) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (route != null) {
                CompositeMetadataCodec.encodeAndAddMetadata(out, CompositeMetadataCodec.ROUTING,
                    CompositeMetadataCodec.routing(route));
            }
            for (MetadataEntry e : entries) {
                CompositeMetadataCodec.encodeAndAddMetadata(out, e.mimeType().toString(), bytes(e.value()));
            }
            return out.toByteArray();
        }
        if (route != null) {
            return CompositeMetadataCodec.routing(route);
        }
        return entries.isEmpty() ? null : bytes(entries.get(0).value());
    }

    private static byte[] bytes(Object v) {
        if (v instanceof RuntimeException) {
            // no Encoder for the value's type
            throw (RuntimeException) v;
        }
        if (v instanceof byte[]) {
            return (byte[]) v;
        }
        if (v instanceof ByteBuffer) {
            ByteBuffer b = ((ByteBuffer) v).duplicate();
            byte[] a = new byte[b.remaining()];
            b.get(a);
            return a;
        }
        return String.valueOf(v).getBytes(StandardCharsets.UTF_8);
    }

    private static class MetadataEntry {
        private final Object value;
        private final MimeType mimeType;

        MetadataEntry(Object value, MimeType mimeType) {
            this.value = value;
            this.mimeType = mimeType;
        }

        public Object value() {
            return value;
        }

        public MimeType mimeType() {
            return mimeType;
        }
    }
}
