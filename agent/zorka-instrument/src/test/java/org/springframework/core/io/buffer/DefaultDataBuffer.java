package org.springframework.core.io.buffer;

/** Fake of Spring's {@code DefaultDataBuffer}: bytes that {@link #consume} reads (then none are readable). */
public class DefaultDataBuffer implements DataBuffer {

    private final byte[] bytes;
    private int read;

    public DefaultDataBuffer(byte[] bytes) {
        this.bytes = bytes;
    }

    @Override
    public int readableByteCount() {
        return bytes.length - read;
    }

    /** @return the readable bytes as text, now read */
    public String consume() {
        String s = new String(bytes, read, bytes.length - read, java.nio.charset.StandardCharsets.UTF_8);
        read = bytes.length;
        return s;
    }
}
