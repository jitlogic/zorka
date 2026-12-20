package io.rsocket.util;

import io.rsocket.Payload;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Fake of rsocket-core's {@code ByteBufPayload}: one reference, released once; a released payload throws. */
public class ByteBufPayload implements Payload {
    private final byte[] data;
    private final byte[] metadata;
    private int refCnt = 1;

    /** Every payload made through this class (of one class loader), for reference count checks. */
    private static final List<ByteBufPayload> CREATED = Collections.synchronizedList(new ArrayList<ByteBufPayload>());

    protected ByteBufPayload(byte[] data, byte[] metadata) {
        this.data = data;
        this.metadata = metadata;
        CREATED.add(this);
    }

    /** @return the reference counts of the payloads made so far, in order */
    public static List<Integer> refCounts() {
        List<Integer> ret = new ArrayList<Integer>();
        synchronized (CREATED) {
            for (ByteBufPayload p : CREATED) {
                ret.add(p.refCnt);
            }
        }
        return ret;
    }

    public static Payload create(String data, byte[] metadata) {
        return new ByteBufPayload(data.getBytes(StandardCharsets.UTF_8), metadata);
    }

    private void ensureAccessible() {
        if (refCnt <= 0) {
            throw new IllegalStateException("IllegalReferenceCountException: refCnt: " + refCnt);
        }
    }

    @Override
    public boolean hasMetadata() {
        ensureAccessible();
        return metadata != null;
    }

    @Override
    public ByteBuffer getMetadata() {
        ensureAccessible();
        return metadata != null ? ByteBuffer.wrap(metadata).asReadOnlyBuffer() : ByteBuffer.allocate(0);
    }

    @Override
    public ByteBuffer getData() {
        ensureAccessible();
        return ByteBuffer.wrap(data).asReadOnlyBuffer();
    }

    @Override
    public String getDataUtf8() {
        ensureAccessible();
        return new String(data, StandardCharsets.UTF_8);
    }

    @Override
    public int refCnt() {
        return refCnt;
    }

    @Override
    public boolean release() {
        ensureAccessible();
        return --refCnt == 0;
    }
}
