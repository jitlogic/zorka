package com.jitlogic.zorka.instrument.messaging.pulsar;

/** Names shared by the {@code messaging/pulsar} Module tests. */
final class PulsarFixture {

    /** Packages of the fakes and of the fake application, loaded through the agent's transformer. */
    static final String[] PREFIXES = {"org.apache.pulsar.", "org.springframework.pulsar.", "com.example.pulsarapp."};

    static final String APP = "com.example.pulsarapp.PulsarScenarios";

    static final String TOPIC = "persistent://public/default/orders";

    private PulsarFixture() {
    }
}
