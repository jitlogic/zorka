package org.springframework.web.socket.sockjs.transport.session;

import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;

import java.net.URI;

/** Test stub under Spring's name: the SockJS session of the WebSocket transport, over a native session. */
public class WebSocketServerSockJsSession extends AbstractSockJsSession {

    private volatile WebSocketSession webSocketSession;

    public WebSocketServerSockJsSession(String id, WebSocketHandler handler) {
        super(id, handler);
    }

    public void initializeDelegateSession(WebSocketSession session) throws Exception {
        this.webSocketSession = session;
        delegateConnectionEstablished();
    }

    /** One SockJS frame: a JSON array of messages (here already split). */
    public void handleMessage(TextMessage message, WebSocketSession wsSession) throws Exception {
        String p = message.getPayload();
        delegateMessages(p.isEmpty() ? new String[0] : p.split("\n"));
    }

    @Override
    public URI getUri() {
        return webSocketSession.getUri();
    }

    @Override
    public HttpHeaders getHandshakeHeaders() {
        return webSocketSession.getHandshakeHeaders();
    }
}
