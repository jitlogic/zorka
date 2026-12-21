package com.rabbitmq.client;

/** Fake of {@code com.rabbitmq.client.LongString}: how string header values arrive. */
public interface LongString {

    byte[] getBytes();

    /** The value as a UTF-8 string. */
    @Override
    String toString();
}
