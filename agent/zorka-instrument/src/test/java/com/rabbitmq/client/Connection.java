package com.rabbitmq.client;

import java.net.InetAddress;

/** Fake of {@code com.rabbitmq.client.Connection}. */
public interface Connection {

    InetAddress getAddress();

    int getPort();

    String getId();
}
