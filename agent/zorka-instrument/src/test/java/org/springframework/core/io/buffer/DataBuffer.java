package org.springframework.core.io.buffer;

/** Fake of Spring's {@code DataBuffer}: its readable bytes only. */
public interface DataBuffer {

    int readableByteCount();
}
