package io.lettuce.core.protocol;

import java.nio.charset.StandardCharsets;

/** 7.x shape: {@code name()} is a default method (abstract in 6.2). */
public interface ProtocolKeyword {

    byte[] getBytes();

    default String name() {
        return new String(getBytes(), StandardCharsets.US_ASCII);
    }
}
