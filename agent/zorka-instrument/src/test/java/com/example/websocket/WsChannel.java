package com.example.websocket;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import reactor.netty.Connection;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

/** A channel on port 8080; its own context and connection. */
public final class WsChannel implements Channel, ChannelHandlerContext, Connection {

    @Override
    public SocketAddress localAddress() {
        return new InetSocketAddress("127.0.0.1", 8080);
    }

    @Override
    public boolean isActive() {
        return true;
    }

    @Override
    public Channel channel() {
        return this;
    }
}
