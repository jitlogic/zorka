package io.lettuce.core.protocol;

import java.nio.charset.StandardCharsets;

/** The keyword enum: {@code name()} of every version. */
public enum CommandType implements ProtocolKeyword {

    GET, SET, LPUSH, MULTI, EXEC;

    @Override
    public byte[] getBytes() {
        return name().getBytes(StandardCharsets.US_ASCII);
    }
}
