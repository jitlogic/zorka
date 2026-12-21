package org.springframework.amqp.rabbit.connection;

import org.springframework.amqp.core.ReturnedMessage;

import java.util.concurrent.CompletableFuture;

/**
 * Fake of {@code org.springframework.amqp.rabbit.connection.CorrelationData}: the id, the returned message and the
 * future of the confirm, completed by the channel before {@code doHandleConfirm} as in spring-rabbit.
 */
public class CorrelationData {
    private final String id;
    private final CompletableFuture<Confirm> future = new CompletableFuture<Confirm>();
    private volatile ReturnedMessage returned;

    public CorrelationData(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public CompletableFuture<Confirm> getFuture() {
        return future;
    }

    public ReturnedMessage getReturned() {
        return returned;
    }

    public void setReturned(ReturnedMessage returned) {
        this.returned = returned;
    }

    /** Fake of {@code CorrelationData.Confirm}. */
    public static class Confirm {
        private final boolean ack;
        private final String reason;

        public Confirm(boolean ack, String reason) {
            this.ack = ack;
            this.reason = reason;
        }

        public boolean isAck() {
            return ack;
        }

        public String getReason() {
            return reason;
        }
    }
}
