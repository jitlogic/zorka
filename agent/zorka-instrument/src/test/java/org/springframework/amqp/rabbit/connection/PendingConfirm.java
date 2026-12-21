package org.springframework.amqp.rabbit.connection;

/** Fake of {@code org.springframework.amqp.rabbit.connection.PendingConfirm}. */
public class PendingConfirm {
    private final CorrelationData correlationData;
    private final long timestamp;
    private volatile String cause;
    private volatile boolean returned;

    public PendingConfirm(CorrelationData correlationData, long timestamp) {
        this.correlationData = correlationData;
        this.timestamp = timestamp;
    }

    public CorrelationData getCorrelationData() {
        return correlationData;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getCause() {
        return cause;
    }

    public void setCause(String cause) {
        this.cause = cause;
    }

    public boolean isReturned() {
        return returned;
    }

    public void setReturned(boolean returned) {
        this.returned = returned;
    }
}
