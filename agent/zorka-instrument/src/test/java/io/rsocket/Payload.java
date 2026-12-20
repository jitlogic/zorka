package io.rsocket;

import java.nio.ByteBuffer;

/** Fake of rsocket-core's {@code Payload} (reference counted data and metadata). */
public interface Payload {
    boolean hasMetadata();

    /** A view of the metadata; reference counts unchanged. Throws on a released payload. */
    ByteBuffer getMetadata();

    ByteBuffer getData();

    String getDataUtf8();

    int refCnt();

    boolean release();
}
