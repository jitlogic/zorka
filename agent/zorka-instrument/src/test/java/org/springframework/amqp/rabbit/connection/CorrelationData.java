package org.springframework.amqp.rabbit.connection;

/** Fake of {@code org.springframework.amqp.rabbit.connection.CorrelationData}. */
public class CorrelationData {
    private final String id;

    public CorrelationData(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }
}
