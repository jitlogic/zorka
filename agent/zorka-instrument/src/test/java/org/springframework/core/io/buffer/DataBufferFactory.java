package org.springframework.core.io.buffer;

/** Fake of Spring's {@code DataBufferFactory}. */
public interface DataBufferFactory {

    DataBuffer wrap(byte[] bytes);
}
