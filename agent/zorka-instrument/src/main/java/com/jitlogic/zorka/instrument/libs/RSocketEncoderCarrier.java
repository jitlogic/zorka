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

import com.jitlogic.zorka.api.CarrierAccess;
import com.jitlogic.zorka.api.Dyn;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@link CarrierAccess} on the request metadata of Spring's {@code MetadataEncoder}, through a {@link Holder} the
 * Module makes per request around the encoder (never handed to the application).
 * <ul>
 *   <li>{@code get} reads the encoder's {@code metadataEntries}: a Zipkin tracing entry answers {@code b3} and
 *       {@code x-b3-*}, an entry whose mime type is a header name answers that header; so a context the application
 *       put there is never overwritten and becomes a link.</li>
 *   <li>{@code set} only collects the trace context headers the tracer writes ({@code traceparent}, {@code b3},
 *       {@code x-b3-*}, {@code uber-trace-id}); {@link #flush} then adds one Zipkin tracing entry made from them
 *       with the encoder's public {@code metadata(Object, MimeType)}, whatever the propagation mode;
 *       {@link #undo} takes it out again once the entries are encoded.</li>
 * </ul>
 * The {@code MimeType} of the entry is made once per class of the encoder's {@code metadataMimeType} field, with the
 * public {@code (String, String)} constructor of that class: no class is looked up by name.
 */
final class RSocketEncoderCarrier implements CarrierAccess {

    /** The per-request carrier: the encoder and the headers the tracer wrote. */
    static final class Holder {
        final Object encoder;
        final boolean writable;
        final Map<String, String> written = new LinkedHashMap<String, String>();
        /** The encoder's entries, read once. */
        RSocketMetadata entries;
        /** The value of the tracing entry {@link #flush} added, until {@link #undo} removes it. */
        byte[] added;
        /** The span id in that entry. */
        String addedSpanId;

        /**
         * @param writable false when the encoder encodes a list other than its {@code metadataEntries} (resolved
         *                 asynchronous values): an entry added now would not be sent, so nothing is written
         */
        Holder(Object encoder, boolean writable) {
            this.encoder = encoder;
            this.writable = writable;
        }
    }

    private static final String[] WRITTEN = {"traceparent", "b3", "x-b3-traceid", "x-b3-spanid", "x-b3-parentspanid",
        "x-b3-sampled", "x-b3-flags", "uber-trace-id"};

    /** The Zipkin {@code MimeType} of a {@code MimeType} class, or the reason there is none. */
    private static final ClassValue<Object> ZIPKIN_TYPE = new ClassValue<Object>() {
        @Override
        protected Object computeValue(Class<?> type) {
            try {
                Constructor<?> c = type.getConstructor(String.class, String.class);
                return c.newInstance("message", "x.rsocket.tracing-zipkin.v0");
            } catch (InvocationTargetException e) {
                return new IllegalStateException("no MimeType from " + type.getName() + ": " + e.getCause());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return new IllegalStateException("no MimeType from " + type.getName() + ": " + e);
            }
        }
    };

    private final Dyn dyn;

    RSocketEncoderCarrier(Dyn dyn) {
        this.dyn = dyn;
    }

    @Override
    public String get(Object carrier, String name) {
        Holder h = (Holder) carrier;
        String v = h.written.get(name);
        if (v != null) {
            return v;
        }
        if (h.entries == null) {
            h.entries = entries(dyn, h.encoder);
        }
        return h.entries.header(name);
    }

    @Override
    public void set(Object carrier, String name, String value) {
        Holder h = (Holder) carrier;
        if (!h.writable) {
            throw new IllegalStateException("metadata of resolved asynchronous values: nothing written");
        }
        for (String w : WRITTEN) {
            if (w.equals(name)) {
                h.written.put(name, value);
            }
        }
    }

    /**
     * Adds the Zipkin tracing entry made from the collected headers to the encoder.
     *
     * @return the entry added, or null when nothing was collected or the encoder refused it
     */
    ZipkinTracingEntry flush(Holder h) {
        if (h == null || h.written.isEmpty() || !h.writable) {
            return null;
        }
        ZipkinTracingEntry z = ZipkinTracingEntry.fromHeaders(h.written);
        Object mime = dyn.field(h.encoder, "metadataMimeType");
        if (z == null || mime == null) {
            return null;
        }
        Object type = ZIPKIN_TYPE.get(mime.getClass());
        if (type instanceof RuntimeException) {
            return null;
        }
        byte[] value = z.encode();
        try {
            dyn.callOrThrow(h.encoder, "metadata", value, type);
            h.added = value;
            h.addedSpanId = z.spanId();
            return z;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /**
     * Removes the tracing entry {@link #flush} added (the entry holding that very array) from the encoder's
     * {@code metadataEntries}, so that the next encoding of the same encoder (a retried or re-subscribed request)
     * starts from the application's own entries again; never throws.
     */
    void undo(Holder h) {
        byte[] value = h != null ? h.added : null;
        if (value == null) {
            return;
        }
        h.added = null;
        try {
            Object list = dyn.field(h.encoder, "metadataEntries");
            if (list instanceof List) {
                for (Iterator<?> it = ((List<?>) list).iterator(); it.hasNext(); ) {
                    if (dyn.field(it.next(), "value") == value) {
                        it.remove();
                        return;
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            // the entry stays: the next encoding reads it as a context of the application (a link)
        }
    }

    /** What the encoder's entries hold; never throws. */
    static RSocketMetadata entries(Dyn dyn, Object encoder) {
        ZipkinTracingEntry zipkin = null;
        Map<String, String> headers = null;
        try {
            for (Object e : dyn.each(dyn.field(encoder, "metadataEntries"))) {
                Object mt = dyn.field(e, "mimeType");
                if (mt == null) {
                    continue;
                }
                String mime = mt.toString().toLowerCase(Locale.ROOT);
                if (RSocketMetadata.ZIPKIN_MIME.equals(mime)) {
                    ByteBuffer b = bytes(dyn, dyn.field(e, "value"));
                    if (zipkin == null && b != null) {
                        zipkin = ZipkinTracingEntry.decode(b);
                    }
                } else if (RSocketMetadata.contextHeader(mime)) {
                    ByteBuffer b = bytes(dyn, dyn.field(e, "value"));
                    if (b != null) {
                        if (headers == null) {
                            headers = new HashMap<String, String>();
                        }
                        if (!headers.containsKey(mime)) {
                            headers.put(mime, RSocketMetadata.utf8(b));
                        }
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            return RSocketMetadata.EMPTY;
        }
        return zipkin == null && headers == null ? RSocketMetadata.EMPTY
            : new RSocketMetadata(null, zipkin, headers != null ? headers : new HashMap<String, String>());
    }

    /** The bytes of an entry value the application gave: a String, a byte array, a ByteBuffer or a Netty ByteBuf. */
    private static ByteBuffer bytes(Dyn dyn, Object v) {
        if (v instanceof String) {
            return ByteBuffer.wrap(((String) v).getBytes(StandardCharsets.UTF_8));
        }
        if (v instanceof byte[]) {
            return ByteBuffer.wrap((byte[]) v);
        }
        if (v instanceof ByteBuffer) {
            return ((ByteBuffer) v).duplicate();
        }
        if (v != null && v.getClass().getName().startsWith("io.netty.buffer.")) {
            Object b = dyn.callOrThrow(v, "nioBuffer");
            return b instanceof ByteBuffer ? (ByteBuffer) b : null;
        }
        return null;
    }
}
