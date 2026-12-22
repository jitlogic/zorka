package com.example.websocket;

import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.sockjs.transport.session.AbstractSockJsSession;

import java.net.URI;

/** A SockJS session of an HTTP transport (xhr): its URI is the transport URL of the session, its
 * handshake headers are those of a plain HTTP request. */
public class XhrSockJsSession extends AbstractSockJsSession {

    private final URI uri;

    public XhrSockJsSession(String uri, WebSocketHandler handler) {
        super("xhr", handler);
        this.uri = URI.create(uri);
    }

    @Override
    public URI getUri() {
        return uri;
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
        return new HttpHeaders();
    }
}
