package org.springframework.core.io.buffer;

/** Test stub under Spring's name: a buffer over a byte array. */
public class DefaultDataBuffer implements DataBuffer {

    private final byte[] bytes;

    public DefaultDataBuffer(byte[] bytes) {
        this.bytes = bytes;
    }

    @Override
    public int readableByteCount() {
        return bytes.length;
    }
}
