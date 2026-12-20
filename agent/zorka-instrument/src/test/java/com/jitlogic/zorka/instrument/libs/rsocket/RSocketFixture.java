package com.jitlogic.zorka.instrument.libs.rsocket;

final class RSocketFixture {

    /** Packages of the fakes and of the fake application, loaded through the agent's transformer. */
    static final String[] PREFIXES = {"io.rsocket.", "io.netty.", "reactor.", "org.reactivestreams.",
        "org.springframework.messaging.rsocket.", "org.springframework.util.", "com.example.rsocketapp."};

    static final String APP = "com.example.rsocketapp.RSocketScenarios";

    private RSocketFixture() {
    }
}
