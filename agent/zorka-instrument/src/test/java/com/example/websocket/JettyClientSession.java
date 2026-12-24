package com.example.websocket;

import org.springframework.http.HttpHeaders;

/**
 * A session of Spring 6.0's {@code JettyWebSocketClient}, as Jetty 11 gives it: its upgrade request has no header map,
 * so the session's handshake headers are empty (not null), and the upgrade request's {@code Sec-WebSocket-Version} is
 * not among them. Only the application's headers are seen, as with {@link FakeSession} of a client.
 */
public class JettyClientSession extends FakeSession {

    public JettyClientSession(String uri) {
        super(uri, true);
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
        return new HttpHeaders();
    }
}
