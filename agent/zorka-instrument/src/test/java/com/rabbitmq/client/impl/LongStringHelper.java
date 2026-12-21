package com.rabbitmq.client.impl;

import com.rabbitmq.client.LongString;

import java.nio.charset.StandardCharsets;

/** Fake of {@code com.rabbitmq.client.impl.LongStringHelper}. */
public final class LongStringHelper {

    private LongStringHelper() {
    }

    public static LongString asLongString(String s) {
        return new ByteArrayLongString(s.getBytes(StandardCharsets.UTF_8));
    }

    /** Fake of {@code LongStringHelper.ByteArrayLongString}. */
    private static final class ByteArrayLongString implements LongString {
        private final byte[] bytes;

        ByteArrayLongString(byte[] bytes) {
            this.bytes = bytes;
        }

        @Override
        public byte[] getBytes() {
            return bytes;
        }

        @Override
        public String toString() {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }
}
