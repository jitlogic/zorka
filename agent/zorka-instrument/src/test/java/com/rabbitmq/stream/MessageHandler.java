package com.rabbitmq.stream;

/** The application's consumer callback. */
public interface MessageHandler {

    void handle(Context context, Message message);

    /** The context of a delivery. */
    interface Context {

        String stream();
    }
}
