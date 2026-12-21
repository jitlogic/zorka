package com.rabbitmq.stream;

/** The outcome of one message: the client constructs it on every completion path. */
public class ConfirmationStatus {

    private final Message message;
    private final boolean confirmed;
    private final short code;

    public ConfirmationStatus(Message message, boolean confirmed, short code) {
        this.message = message;
        this.confirmed = confirmed;
        this.code = code;
    }

    public Message getMessage() {
        return message;
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public short getCode() {
        return code;
    }
}
