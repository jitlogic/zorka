package com.example.webflux;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import reactor.netty.Connection;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/** A channel on a local port; its own context and connection. */
public final class FakeChannel implements Channel, ChannelHandlerContext, Connection {

    private final int port;
    private volatile boolean active = true;

    public FakeChannel(int port) {
        this.port = port;
    }

    @Override
    public SocketAddress localAddress() {
        return new InetSocketAddress("127.0.0.1", port);
    }

    @Override
    public boolean isActive() {
        return active;
    }

    /** The peer has gone: the channel is no longer active. */
    public void deactivate() {
        active = false;
    }

    @Override
    public Channel channel() {
        return this;
    }
}
