package org.springframework.web.reactive.socket.adapter;

import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.web.reactive.socket.HandshakeInfo;
import org.springframework.web.reactive.socket.WebSocketSession;

/** Test stub under Spring's name: the base of every reactive session adapter, with its one protected constructor. */
public abstract class AbstractWebSocketSession<T> implements WebSocketSession {

    private final T delegate;
    private final String id;
    private final HandshakeInfo handshakeInfo;

    protected AbstractWebSocketSession(T delegate, String id, HandshakeInfo info, DataBufferFactory bufferFactory) {
        this.delegate = delegate;
        this.id = id;
        this.handshakeInfo = info;
    }

    protected T getDelegate() {
        return delegate;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public HandshakeInfo getHandshakeInfo() {
        return handshakeInfo;
    }
}
