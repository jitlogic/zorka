package com.jitlogic.zorka.instrument.libs.websocket;

/** Names shared by the WebSocket Module tests. */
final class WebSocketFixture {

    /** Packages of the fakes, of the fake application and the servlet of a SockJS HTTP request, loaded through the agent's transformer. */
    static final String[] PREFIXES = {"org.springframework.web.socket.", "org.springframework.web.reactive.socket.",
        "org.springframework.messaging.", "org.springframework.core.io.buffer.", "org.apache.commons.logging.",
        "reactor.netty.", "io.netty.", "com.example.websocket.",
        "com.example.http.TestServlet"};

    static final String APP = "com.example.websocket.WebSocketScenarios";

    private WebSocketFixture() {
    }
}
