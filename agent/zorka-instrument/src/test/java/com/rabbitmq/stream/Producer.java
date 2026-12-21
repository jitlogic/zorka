package com.rabbitmq.stream;

/** A stream producer. */
public interface Producer {

    void send(Message message, ConfirmationHandler confirmationHandler);
}
