package com.jitlogic.zorka.instrument.messaging.amqp;

/** Names shared by the {@code messaging/amqp} Module tests. */
final class AmqpFixture {

    /** Packages of the fakes and of the fake application, loaded through the agent's transformer. */
    static final String[] PREFIXES = {"org.apache.qpid.protonj2.", "org.springframework.amqp.", "com.example.amqpapp."};

    static final String APP = "com.example.amqpapp.AmqpScenarios";

    private AmqpFixture() {
    }
}
