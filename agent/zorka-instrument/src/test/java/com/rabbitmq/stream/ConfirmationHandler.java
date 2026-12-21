package com.rabbitmq.stream;

/** The application's callback of a send. */
public interface ConfirmationHandler {

    void handle(ConfirmationStatus confirmationStatus);
}
