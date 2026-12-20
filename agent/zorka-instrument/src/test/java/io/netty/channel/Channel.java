package io.netty.channel;

import java.net.SocketAddress;

/** Test stub under Netty's name: a channel with its local address. */
public interface Channel {

    SocketAddress localAddress();

    boolean isActive();
}
