package org.springframework.core.io.buffer;

/** Fake of Spring's {@code DefaultDataBufferFactory}. */
public class DefaultDataBufferFactory implements DataBufferFactory {

    public static final DefaultDataBufferFactory sharedInstance = new DefaultDataBufferFactory();

    @Override
    public DataBuffer wrap(byte[] bytes) {
        return new DefaultDataBuffer(bytes);
    }
}
