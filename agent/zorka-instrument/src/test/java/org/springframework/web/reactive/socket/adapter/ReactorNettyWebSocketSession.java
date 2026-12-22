package org.springframework.web.reactive.socket.adapter;

import org.springframework.web.reactive.socket.HandshakeInfo;

/** Test stub under Spring's name: a Reactor Netty session, open until {@link #close()}. */
public class ReactorNettyWebSocketSession extends AbstractWebSocketSession<Object> {

    private volatile boolean open = true;

    public ReactorNettyWebSocketSession(Object inbound, Object outbound, HandshakeInfo info, Object bufferFactory) {
        super(inbound, "reactive", info, null);
    }

    @Override
    public boolean isOpen() {
        return open;
    }

    public void close() {
        open = false;
    }
}
